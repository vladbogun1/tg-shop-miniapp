package com.maxsolch.shop.procurement.domain.evidence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Is the purchase price of a line plausible for this very product and variant? Compared with its last real purchases
 * and with the retail price; delivery is not part of either side. A strange price is never corrected here, only asked.
 */
public final class PriceGuard {

    private static final int HISTORY = 5;
    private static final int ENOUGH = 3;

    /** One earlier purchase line (several units of one line are one observation), the unit price in UAH. */
    public record Purchase(long unitMinor, LocalDate on) {
    }

    /** OK; REREAD — read the number again, then ask; ASK — ask whatever the readings say (Q9). */
    public enum Verdict { OK, REREAD, ASK }

    public enum Reason { FAR_FROM_HISTORY, VERY_FAR_FROM_HISTORY, ABOVE_RETAIL, BELOW_TENTH_OF_RETAIL, MAYBE_SEPARATOR }

    /** @param medianMinor of the history that was used; null = too few purchases */
    public record Decision(Verdict verdict, List<Reason> reasons, Long medianMinor) {
    }

    private PriceGuard() {
    }

    public static Decision check(long unitMinor, Long retailMinor, List<Purchase> history, LocalDate asOf) {
        List<Reason> reasons = new ArrayList<>();
        Verdict verdict = Verdict.OK;
        Long median = median(history, asOf);
        if (median != null && median > 0) {
            if (unitMinor * 10 < median * 3 || unitMinor > median * 3) {
                verdict = Verdict.ASK;
                reasons.add(Reason.VERY_FAR_FROM_HISTORY);
            } else if (unitMinor * 10 < median * 7 || unitMinor * 10 > median * 14) {
                verdict = Verdict.REREAD;
                reasons.add(Reason.FAR_FROM_HISTORY);
            }
        }
        if (retailMinor != null && retailMinor > 0) {
            if (unitMinor > retailMinor) {
                verdict = Verdict.ASK;
                reasons.add(Reason.ABOVE_RETAIL);
            } else if (unitMinor * 10 < retailMinor) {
                verdict = Verdict.ASK;
                reasons.add(Reason.BELOW_TENTH_OF_RETAIL);
            }
        }
        if (verdict != Verdict.OK && median != null && (tenfold(unitMinor, median) || tenfold(median, unitMinor))) {
            reasons.add(Reason.MAYBE_SEPARATOR);
        }
        return new Decision(verdict, List.copyOf(reasons), median);
    }

    private static Long median(List<Purchase> history, LocalDate asOf) {
        List<Long> last = history.stream()
                .filter(p -> !p.on().isAfter(asOf) && !p.on().isBefore(asOf.minusDays(365)))
                .sorted(Comparator.comparing(Purchase::on).reversed()).limit(HISTORY)
                .map(Purchase::unitMinor).sorted().toList();
        if (last.size() < ENOUGH) {
            return null;
        }
        int mid = last.size() / 2;
        return last.size() % 2 == 1 ? last.get(mid) : (last.get(mid - 1) + last.get(mid)) / 2;
    }

    /** {@code big} is about ×10 or ×100 of {@code small} (within a fifth). */
    private static boolean tenfold(long big, long small) {
        return near(big, small * 10) || near(big, small * 100);
    }

    private static boolean near(long a, long b) {
        return b > 0 && Math.abs(a - b) * 5 <= b;
    }
}
