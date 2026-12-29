package com.maxsolch.shop.order.app;

import com.maxsolch.shop.customer.domain.User;
import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderMessage;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Gives a guest order to an account, one order in one transaction. Whose order it is, {@link GuestOrderClaims} checks. */
@Service
class GuestOrderMove {

    private final OrderGuestRepository guests;
    private final OrderRepository orders;
    private final OrderOps ops;
    private final OrderOnlinePayments payments;
    private final Mailer mailer;
    private final GuestHeldLetters held;
    private final ActivityLog activity;
    private final DomainEvents events;

    GuestOrderMove(OrderGuestRepository guests, OrderRepository orders, OrderOps ops, OrderOnlinePayments payments,
                   Mailer mailer, GuestHeldLetters held, ActivityLog activity, DomainEvents events) {
        this.guests = guests;
        this.orders = orders;
        this.ops = ops;
        this.payments = payments;
        this.mailer = mailer;
        this.held = held;
        this.activity = activity;
        this.events = events;
    }

    /** Paid as much as it needs online: an unpaid guest order lives by rules of its own (an hour to pay). */
    static boolean allowed(Order order) {
        return order.isGuest() && order.isPaid() && OrderMoney.amountDueMinor(order) == 0;
    }

    /** {@code email} is the mailbox the customer proved to be theirs; a second tap changes nothing. */
    @Transactional
    public void toAccount(byte[] orderId, User customer, String email) {
        Order order = ops.lock(orderId);
        long userId = customer.getTelegramUserId();
        OrderGuest guest = guests.findById(orderId).filter(g -> g.getEmail().equals(email))
                .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_NOT_FOUND));
        if (order.getArchivedAt() != null) {
            throw new DomainException.NotFound(OrderError.ORDER_NOT_FOUND);
        }
        if (!order.isGuest()) {
            if (order.getUserId() != null && order.getUserId() == userId) {
                return;
            }
            throw new DomainException.Conflict(OrderError.GUEST_ORDER_TAKEN);
        }
        if (!allowed(order) || payments.hasPaymentInFlight(orderId)) {
            throw new DomainException.Conflict(OrderError.GUEST_ORDER_UNPAID);
        }
        order.moveToAccount(userId, customer.getUsername());
        orders.save(order);
        List<OrderMessage> answers = held.takeAnswers(orderId);
        mailer.cancel(orderId);
        activity.recordAfterCommit(activity.fromRequest("GUEST_ORDER_ADDED").order(orderId)
                .text("Покупатель сам добавил заказ #" + UuidUtil.toString(orderId).substring(0, 8)
                        + " в свой аккаунт, письма на " + Letter.mask(guest.getEmail()) + " больше не идут"));
        events.publish(new OrderEvents.Claimed(orderId));
        answers.forEach(m -> events.publish(MessageService.posted(orderId, true, m))); // now by the bot
    }
}
