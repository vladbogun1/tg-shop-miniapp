package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.PaymentTerms;
import com.maxsolch.shop.order.infra.OrderProperties;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.MoneyFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/** The transaction of {@link OrderPaymentTerms}: locks the order, applies the new terms, publishes the edit. */
@Service
class OrderPaymentTermsChange {

    /** The saved order and what the audit says about it. */
    record Applied(Order order, String audit) {
    }

    private final OrderOps ops;
    private final OrderRepository orders;
    private final OrderPaymentOptions options;
    private final ParcelGuard parcels;
    private final DomainEvents events;
    private final OrderProperties props;

    OrderPaymentTermsChange(OrderOps ops, OrderRepository orders, OrderPaymentOptions options, ParcelGuard parcels,
                            DomainEvents events, OrderProperties props) {
        this.ops = ops;
        this.orders = orders;
        this.options = options;
        this.parcels = parcels;
        this.events = events;
        this.props = props;
    }

    /** @param seenReceivedMinor what had been received when the admin chose: another sum means another choice */
    @Transactional
    public Applied apply(byte[] orderId, PaymentTerms.Choice choice, long seenReceivedMinor) {
        Order order = ops.lock(orderId);
        parcels.requireNotHandedOver(order);
        if (Math.max(0, order.getReceivedMinor()) != seenReceivedMinor) {
            throw new DomainException.Conflict(OrderError.PAYMENT_TERMS_STALE);
        }
        long prepayment = PaymentTerms.prepaymentMinor(order, choice);
        String before = order.getPaymentOptionTitle();
        Instant due = ops.now().plus(Duration.ofHours(Math.max(1, props.getPayment().getDueHours())));
        OrderPaymentOptions.Option option = option(prepayment);
        order.changePaymentTerms(option.id(), option.title(), prepayment,
                choice.optional() && choice.mode() != PaymentTerms.Mode.REST_ON_DELIVERY,
                PaymentTerms.deadline(order, due));
        Order saved = orders.save(order);
        events.publish(OrderEvents.Edited.of(saved.getId(), OrderEvents.EditKind.PAYMENT, true));
        return new Applied(saved, audit(saved, before));
    }

    /** The shop's own option with this online part, also a switched-off one; otherwise a title made for the sum. */
    private OrderPaymentOptions.Option option(long prepayment) {
        return options.findOnline(prepayment).orElseGet(() -> new OrderPaymentOptions.Option(null,
                titleFor(prepayment), prepayment > 0, prepayment));
    }

    /** The title of terms no option of the shop has; the customer reads its translation ({@link OrderDetailView}). */
    static String titleFor(long prepayment) {
        return prepayment == 0 ? "Полная оплата онлайн" : "Предоплата " + MoneyFormat.uah(prepayment) + " онлайн";
    }

    private static String audit(Order order, String before) {
        long due = OrderMoney.amountDueMinor(order);
        return "оплата: " + (before == null ? "—" : before) + " → " + order.getPaymentOptionTitle()
                + "; получено " + MoneyFormat.uah(OrderMoney.receivedMinor(order))
                + ", онлайн " + MoneyFormat.uah(due)
                + (due > 0 && order.isBalanceOnDelivery() ? " (по желанию)" : "")
                + ", при получении " + MoneyFormat.uah(OrderMoney.codMinor(order) - due);
    }
}
