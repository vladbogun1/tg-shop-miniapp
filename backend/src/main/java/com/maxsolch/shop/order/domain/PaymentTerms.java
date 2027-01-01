package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.MoneyFormat;

import java.time.Instant;

/**
 * «Изменить оплату»: how an order that is already placed gets paid from now on. Everything is expressed by the three
 * fields an order already has: the online part (prepayment; 0 = the whole total), whether that part may come
 * наложкой instead, and the deadline. Another way to pay is one more {@link Mode} here.
 */
public final class PaymentTerms {

    /** The least an unpaid order pays online: the prepayment that covers the delivery both ways. */
    public static final long MIN_ONLINE_MINOR = 10_000;

    public enum Mode {
        /** Everything that is left is paid online. */
        FULL,
        /** A sum the admin names is paid online now, the rest on delivery. */
        CUSTOM,
        /** Nothing more online: the rest on delivery. With nothing received yet, the least prepayment first. */
        REST_ON_DELIVERY
    }

    /**
     * What the admin chose.
     *
     * @param amountMinor the sum to ask online now, for {@link Mode#CUSTOM} only
     * @param optional    not paid online — the parcel still goes, with наложка for the rest
     */
    public record Choice(Mode mode, long amountMinor, boolean optional) {
    }

    private PaymentTerms() {
    }

    /** The online part of the order under this choice, 0 = the whole total. Throws when the order cannot take it. */
    public static long prepaymentMinor(Order order, Choice choice) {
        long received = Math.max(0, order.getReceivedMinor());
        long rest = order.getTotalMinor() - received;
        requireChangeable(order, rest);
        requireFits(order, choice, received);
        long online = switch (choice.mode()) {
            case FULL -> order.getTotalMinor();
            case CUSTOM -> received + requireSum(choice.amountMinor(), received > 0 ? 1 : MIN_ONLINE_MINOR, rest);
            case REST_ON_DELIVERY -> received > 0 ? received : MIN_ONLINE_MINOR;
        };
        return online >= order.getTotalMinor() ? 0 : online;
    }

    /** The later of the deadline the order already has and {@code due}: a postponed order is not cut short. */
    public static Instant deadline(Order order, Instant due) {
        Instant current = order.getPaymentDueAt();
        return current != null && current.isAfter(due) ? current : due;
    }

    private static void requireChangeable(Order order, long rest) {
        order.requireEditable();
        if (order.getExchangeOfOrderId() != null || order.getRefundedMinor() > 0) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_TERMS_NOT_ALLOWED);
        }
        if (rest <= 0) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_TERMS_NOTHING_LEFT);
        }
    }

    private static void requireFits(Order order, Choice choice, long received) {
        boolean pickup = order.getDeliveryMethod() == DeliveryMethod.PICKUP;
        if (pickup && choice.mode() != Mode.FULL) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_TERMS_PICKUP);
        }
        boolean mayBeOptional = received > 0 && order.isPaid() && !order.isGuest() && !pickup;
        if (choice.optional() && choice.mode() != Mode.REST_ON_DELIVERY && !mayBeOptional) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_TERMS_OPTIONAL);
        }
    }

    private static long requireSum(long amount, long least, long rest) {
        if (amount > rest || amount < Math.min(least, rest)) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_TERMS_AMOUNT,
                    MoneyFormat.uah(Math.min(least, rest)), MoneyFormat.uah(rest));
        }
        return amount;
    }
}
