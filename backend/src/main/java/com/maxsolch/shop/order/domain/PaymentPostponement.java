package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.platform.error.DomainException;

import java.time.Duration;
import java.time.Instant;

/**
 * «Отложить»: the customer asked to wait for the money, so the admin moves the online payment deadline and the
 * order is not cancelled for non-payment until then. Only a NEW order has that clock running.
 */
public final class PaymentPostponement {

    public static final int MAX_DAYS = 30;

    private PaymentPostponement() {
    }

    /** The order waits {@code days} days counted from {@code now}, whatever deadline it had. */
    public static void postpone(Order order, int days, Instant now) {
        if (!waitsForPayment(order)) {
            throw new DomainException.BadRequest(OrderError.POSTPONE_NOT_WAITING);
        }
        order.postponePayment(now.plus(Duration.ofDays(days)), now);
    }

    /** Waiting for the money by agreement right now: once paid, approved or rejected it is an ordinary order again. */
    public static boolean active(Order order) {
        return order.getPaymentPostponedAt() != null && waitsForPayment(order);
    }

    /** Merging a postponed order into one that waits too: the customer keeps the later of the two deadlines. */
    public static void carryOver(Order from, Order to) {
        if (active(from) && waitsForPayment(to) && from.getPaymentDueAt().isAfter(to.getPaymentDueAt())) {
            to.postponePayment(from.getPaymentDueAt(), from.getPaymentPostponedAt());
        }
    }

    /** The timeout clock is running: nothing has arrived yet. A top-up of a paid order has no deadline. */
    private static boolean waitsForPayment(Order order) {
        return order.getStatus() == OrderStatus.NEW && order.getPaymentDueAt() != null
                && !order.isPaid() && order.getReceivedMinor() <= 0 && OrderMoney.onlinePaymentMissing(order);
    }

    /** Hours the customer had to pay: {@code usual}, or from the order to the postponed deadline. */
    public static int hoursToPay(Order order, int usual) {
        if (order.getPaymentPostponedAt() == null || order.getCreatedAt() == null || order.getPaymentDueAt() == null) {
            return usual;
        }
        return (int) Math.max(1, Duration.between(order.getCreatedAt(), order.getPaymentDueAt()).toHours());
    }
}
