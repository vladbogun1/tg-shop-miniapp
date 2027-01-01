package com.maxsolch.shop.order.domain;

import java.util.List;

/**
 * What the shop keeps when a shipped parcel is refused (owner's rule of 25.10.2026, made exact on 01.01.2027): the
 * prepayment pays for the delivery both ways, so at most {@link PaymentTerms#MIN_ONLINE_MINOR} stays, however much
 * was paid online. An order paid in full from the start owes nothing for the refusal.
 */
public final class RefusalFee {

    private RefusalFee() {
    }

    /** @param journal the money movements of the order, oldest first */
    public static long keptMinor(Order order, List<OrderMoneyMovement> journal) {
        long kept = OrderMoney.keptMinor(order);
        if (kept <= 0 || order.getPrepaymentMinor() <= 0 && !startedWithPrepayment(order, journal)) {
            return 0;
        }
        return Math.min(kept, PaymentTerms.MIN_ONLINE_MINOR);
    }

    /**
     * A prepaid order switched to the full online payment has no prepayment any more, only the journal remembers it:
     * the first money was exactly the prepayment, and it did not pay for the whole order. When in doubt — no.
     */
    private static boolean startedWithPrepayment(Order order, List<OrderMoneyMovement> journal) {
        List<OrderMoneyMovement> payments = journal.stream()
                .filter(m -> OrderMoneyMovement.Kind.PAYMENT.name().equals(m.getKind())).toList();
        return !payments.isEmpty() && payments.get(0).getAmountMinor() == PaymentTerms.MIN_ONLINE_MINOR
                && (payments.size() > 1 || order.getReceivedMinor() < order.getTotalMinor());
    }
}
