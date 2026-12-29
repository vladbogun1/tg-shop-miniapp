package com.maxsolch.shop.order.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.RejectReason;
import com.maxsolch.shop.order.domain.OrderEvents;

import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderSource;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.domain.PaymentPostponement;
import com.maxsolch.shop.order.domain.RejectCause;
import com.maxsolch.shop.order.domain.RejectReasonCode;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.order.infra.OrderProperties;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * How an order moves through its statuses: approve, ship, deliver, reject (with or without putting the goods
 * back, with the parcel on its way back), the non-payment timeout, and the seller dispatch cards. The rules of
 * each move live in {@link Order}; this class takes the row lock, does what the move costs (stock, money
 * journal) and hands the Telegram side to the after-commit listener.
 */
@Service
public class OrderLifecycle {

    private final OrderOps ops;
    private final OrderRepository orderRepository;
    private final OrderStock stock;
    private final DomainEvents events;
    private final OrderProperties props;
    private final SettingsService settings;

    OrderLifecycle(OrderOps ops, OrderRepository orderRepository, OrderStock stock, DomainEvents events,
                   OrderProperties props, SettingsService settings) {
        this.settings = settings;
        this.ops = ops;
        this.orderRepository = orderRepository;
        this.stock = stock;
        this.events = events;
        this.props = props;
    }

    @Transactional
    public Order approve(byte[] orderId) {
        Order order = ops.lock(orderId);
        requirePaidToApprove(order);
        order.approve(ops.now());
        return ops.afterTransition(order);
    }

    /**
     * «Не одобрять неоплаченные» (on by default): an order whose online payment (or prepayment) has not arrived waits.
     * «При отриманні» and admin orders without a deadline have nothing to wait for.
     */
    private void requirePaidToApprove(Order order) {
        if (!approveBlockedUnpaid(order)) {
            return;
        }
        String shortId = com.maxsolch.shop.platform.util.UuidUtil.toString(order.getId()).substring(0, 8);
        throw new DomainException.BadRequest(order.getPrepaymentMinor() > 0
                ? OrderError.APPROVE_PREPAYMENT_MISSING : OrderError.APPROVE_ONLINE_PAYMENT_MISSING,
                shortId, MoneyFormat.uah(OrderMoney.amountDueMinor(order)));
    }

    /** Whether {@link #approve} would refuse it now for a missing online payment (the admin card greys the button). */
    public boolean approveBlockedUnpaid(Order order) {
        return order.getStatus() == OrderStatus.NEW && OrderMoney.onlinePaymentMissing(order)
                && (order.isGuest() || settings.get(CheckoutSettings.FORBID_APPROVE_UNPAID, true));
    }

    @Transactional
    public Order ship(byte[] orderId, String trackingNumber) {
        return ship(orderId, trackingNumber, false);
    }

    /**
     * @param allowUnpaid the admin confirmed shipping although the online payment (prepayment or
     *                    the whole order) has not arrived, e.g. agreed with the customer in the chat
     */
    @Transactional
    public Order ship(byte[] orderId, String trackingNumber, boolean allowUnpaid) {
        Order order = ops.lock(orderId);
        order.ship(trackingNumber, allowUnpaid, ops.now());
        return ops.afterTransition(order);
    }

    @Transactional
    public Order deliver(byte[] orderId) {
        Order order = ops.lock(orderId);
        long receivedBefore = order.getReceivedMinor();
        order.deliver(ops.now());
        ops.ledger(order, OrderMoneyMovement.Kind.PAYMENT,
                order.getDeliveryMethod() == DeliveryMethod.NOVA_POSHTA
                        ? OrderMoneyMovement.Channel.NP_COD : OrderMoneyMovement.Channel.CASH,
                order.getReceivedMinor() - receivedBefore, OrderMoneyMovement.Source.AUTO, null,
                order.getUncollectedMinor() > 0
                        ? "остаток при получении (частичный выкуп, не выкуплено "
                                + MoneyFormat.uah(order.getUncollectedMinor()) + ")"
                        : "остаток при получении (доставлен)", null);
        return ops.afterTransition(order);
    }

    /**
     * Admin reject/cancel. Allowed from ANY status (incl. DELIVERED, e.g. a customer
     * return at Nova Poshta). {@code restock} controls whether the items go back on the
     * shelf (skip it when the returned goods are not in sellable condition).
     */
    @Transactional
    public Order reject(byte[] orderId, String reason, boolean restock) {
        return reject(orderId, reason, null, restock);
    }

    /**
     * Admin reject with a reason code from the fixed list ({@link RejectReasonCode}) and an
     * optional free-text explanation. Blank text is stored as null, so the customer gets the plain
     * "order rejected" note instead of an empty "Reason:".
     */
    @Transactional
    public Order reject(byte[] orderId, String reason, RejectReasonCode reasonCode, boolean restock) {
        return reject(orderId, reason, reasonCode, restock, false);
    }

    /**
     * @param returnInTransit only for a SHIPPED order (refused at the post office, sent back): the
     *                        goods are not on the shelf yet, so nothing is restocked now; the
     *                        order waits as "parcel on its way back" until it is received
     *                        ({@code ReturnReceiving.receive}).
     */
    @Transactional
    public Order reject(byte[] orderId, String reason, RejectReasonCode reasonCode, boolean restock,
                        boolean returnInTransit) {
        Order order = ops.lock(orderId);
        OrderStatus before = order.getStatus();
        order.requireRejectable();
        Instant now = ops.now();
        boolean inTransit = returnInTransit && before == OrderStatus.SHIPPED;
        if (inTransit) {
            order.markReturnInTransit(now);
        } else if (restock) {
            stock.restoreAll(order);
        }
        long kept = OrderMoney.keptMinor(order);
        if (before == OrderStatus.SHIPPED && kept > 0 && order.getPrepaymentMinor() > 0
                && kept <= order.getPrepaymentMinor()) {
            // Owner rule (25.10.2026): the prepayment of a refused parcel pays for its delivery
            // both ways: it stays with the shop and is never refunded automatically.
            ops.ledger(order, OrderMoneyMovement.Kind.RETAINED, OrderMoneyMovement.Channel.OTHER, kept,
                    OrderMoneyMovement.Source.AUTO, null, "предоплата удержана: доставка", null);
        }
        boolean requestWasOpen = order.isCancelRequestPending();
        if (requestWasOpen) {
            // Rejected by hand while the customer request was open: the request is fulfilled
            // (the refund, if any, stays the admin call; the inbox keeps reminding).
            order.fulfilCancelRequest(now);
        }
        Order saved = ops.reject(order, new RejectCause(now,
                reason == null || reason.isBlank() ? null : reason.trim(),
                reasonCode == null ? null : reasonCode.name(), false));
        if (requestWasOpen) {
            // The customer asked to cancel and got what they asked for: answer like approveCancelRequest does.
            events.publish(new OrderEvents.CancelRequestResolved(saved.getId(), true));
        }
        return saved;
    }

    /** Dispatcher used by the admin board / status PATCH endpoint. */
    @Transactional
    public Order changeStatus(byte[] orderId, OrderStatus target, String trackingNumber,
                              String reason, boolean restock) {
        return changeStatus(orderId, target, trackingNumber, reason, null, restock);
    }

    /** Same, with the structured reject reason. */
    @Transactional
    public Order changeStatus(byte[] orderId, OrderStatus target, String trackingNumber,
                              String reason, RejectReasonCode reasonCode, boolean restock) {
        return changeStatus(orderId, target, trackingNumber, reason, reasonCode, restock, false);
    }

    /** Same, with the admin confirmation to ship without the prepayment, for SHIPPED. */
    @Transactional
    public Order changeStatus(byte[] orderId, OrderStatus target, String trackingNumber,
                              String reason, RejectReasonCode reasonCode, boolean restock, boolean allowUnpaid) {
        return switch (target) {
            case APPROVED -> approve(orderId);
            case SHIPPED -> {
                requireGuestPaid(ops.lock(orderId));
                yield ship(orderId, trackingNumber, allowUnpaid);
            }
            case DELIVERED -> deliver(orderId);
            case REJECTED -> reject(orderId, reason, reasonCode, restock, false);
            case NEW -> throw new DomainException.BadRequest(OrderError.CANNOT_RETURN_TO_NEW);
        };
    }

    /** Nothing is agreed with a guest and nothing is collected on delivery: the admin cannot send the parcel unpaid. */
    private static void requireGuestPaid(Order order) {
        if (order.isGuest() && OrderMoney.onlinePaymentMissing(order)) {
            throw new DomainException.BadRequest(OrderError.GUEST_SHIP_UNPAID,
                    MoneyFormat.uah(OrderMoney.amountDueMinor(order)));
        }
    }

    /**
     * The online payment deadline passed with nothing paid: reject the order (reason
     * PAYMENT_TIMEOUT) and put the goods back on the shelf. Re-checked under the row lock, so a
     * payment that landed meanwhile wins. Returns null when the order no longer qualifies.
     */
    @Transactional
    public Order expireUnpaid(byte[] orderId, Instant now) {
        Order order = ops.lock(orderId);
        if (order.getStatus() != OrderStatus.NEW || order.isPaid() || order.getReceivedMinor() > 0
                || order.getPaymentDueAt() == null || order.getPaymentDueAt().isAfter(now)) {
            return null;
        }
        stock.restoreAll(order);
        return ops.reject(order, new RejectCause(now,
                RejectReason.unpaid(PaymentPostponement.hoursToPay(order,
                        order.isGuest() ? 1 : Math.max(1, props.getPayment().getDueHours()))),
                RejectReasonCode.PAYMENT_TIMEOUT.name(), false));
    }

    /** The admin waits for the customer's money {@code days} more days; under the row lock, so it cannot race the timeout. */
    @Transactional
    public Order postponePayment(byte[] orderId, int days) {
        Order order = ops.lock(orderId);
        PaymentPostponement.postpone(order, days, ops.now());
        return orderRepository.save(order);
    }

    private static boolean pickupByAdmin(Order order) {
        return order.getSource() == OrderSource.ADMIN && order.getDeliveryMethod() == DeliveryMethod.PICKUP;
    }

    /**
     * A NEW «при отриманні» order nobody approved within {@code payment.onDeliveryHoldHours}: rejected like an unpaid
     * one, the goods back on the shelf. Null when it no longer qualifies (approved, paid, switched off, too fresh) or
     * is a pickup the admin entered by hand.
     */
    @Transactional
    public Order expireOnDeliveryHold(byte[] orderId, Instant now) {
        Order order = ops.lock(orderId);
        int hours = settings.get(CheckoutSettings.ON_DELIVERY_HOLD_HOURS, 48);
        if (hours <= 0 || order.getStatus() != OrderStatus.NEW || !order.isPaymentOnDelivery() || order.isPaid()
                || order.getReceivedMinor() > 0 || order.holdStartedAt() == null || pickupByAdmin(order)
                || order.holdStartedAt().plus(java.time.Duration.ofHours(hours)).isAfter(now)) {
            return null;
        }
        stock.restoreAll(order);
        return ops.reject(order, new RejectCause(now, RejectReason.notApproved(hours),
                RejectReasonCode.NO_RESPONSE.name(), false));
    }
}
