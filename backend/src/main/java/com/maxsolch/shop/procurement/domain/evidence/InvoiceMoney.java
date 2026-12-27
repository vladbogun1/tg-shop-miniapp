package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.BatchCost;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The money of ONE supplier document, in its own currency and then in UAH. The printed total decides: it either meets
 * the lines, or it differs by a rounding the shop accepts, or the document is not settled. A missing total is a state of
 * its own and never turns into «сошлось». Discounts are spread by largest remainder, so the lines add up to the kopeck.
 */
public final class InvoiceMoney {

    /** Cents of difference taken as the supplier's rounding whatever the size of the order. */
    private static final long ROUNDING_FLOOR = 3;

    /** @param id the position in the document: ties of a split go to the earlier line */
    public record Line(long id, int qty, long grossMinor) {
    }

    /**
     * @param lineIds  the lines it applies to; empty = the whole document
     * @param included the printed line sums already have it: kept for the record, not subtracted again
     */
    public record Discount(String id, Set<Long> lineIds, long amountMinor, boolean included) {
    }

    /** Delivery or a fee inside the document's total. */
    public record Charge(String id, long amountMinor) {
    }

    public enum Total { EXACT, ROUNDED, MISSING, DIFFERENT }

    public enum Problem { NO_LINES, NEGATIVE_AMOUNT, DISCOUNT_OVER_LINES, TOTAL_DIFFERS, NO_RATE }

    /** @param netUahMinor null while the rate is unknown */
    public record LineMoney(long id, int qty, long grossMinor, long discountMinor, long netMinor, Long netUahMinor) {
    }

    /** @param differenceMinor printed total − what the lines give; null without a printed total */
    public record Invoice(List<LineMoney> lines, long goodsMinor, long netMinor, long chargesMinor, long payableMinor,
                          Long differenceMinor, Total total, Long netUahMinor, Set<Problem> problems) {

        public boolean settled() {
            return problems.isEmpty();
        }
    }

    private InvoiceMoney() {
    }

    /** @param rate UAH per unit of the currency (1 for UAH), null = unknown */
    public static Invoice calculate(List<Line> lines, List<Discount> discounts, List<Charge> charges, Long printedTotalMinor,
                                    BigDecimal rate) {
        Set<Problem> problems = new java.util.TreeSet<>();
        if (lines.isEmpty()) {
            problems.add(Problem.NO_LINES);
        }
        if (lines.stream().anyMatch(l -> l.grossMinor() < 0 || l.qty() < 1) || charges.stream().anyMatch(c -> c.amountMinor() < 0)
                || discounts.stream().anyMatch(d -> d.amountMinor() < 0)) {
            problems.add(Problem.NEGATIVE_AMOUNT);
        }
        Map<Long, Long> net = new LinkedHashMap<>();
        lines.forEach(l -> net.put(l.id(), l.grossMinor()));
        for (Discount d : discounts) {
            if (!d.included() && d.amountMinor() > 0 && !take(net, d.lineIds(), d.amountMinor())) {
                problems.add(Problem.DISCOUNT_OVER_LINES);
            }
        }
        long goods = lines.stream().mapToLong(Line::grossMinor).sum();
        long charged = charges.stream().mapToLong(Charge::amountMinor).sum();
        long payable = sum(net) + charged;
        Long difference = printedTotalMinor == null ? null : printedTotalMinor - payable;
        Total total = total(difference, lines);
        if (total == Total.DIFFERENT) {
            problems.add(Problem.TOTAL_DIFFERS);
        }
        if (total == Total.ROUNDED && !round(net, difference)) {
            total = Total.DIFFERENT;
            problems.add(Problem.TOTAL_DIFFERS);
        }
        if (rate == null || rate.signum() <= 0) {
            problems.add(Problem.NO_RATE);
        }
        Map<Long, Long> uah = problems.contains(Problem.NO_RATE) ? Map.of() : uah(net, rate);
        List<LineMoney> out = new ArrayList<>();
        for (Line l : lines) {
            long n = net.get(l.id());
            out.add(new LineMoney(l.id(), l.qty(), l.grossMinor(), l.grossMinor() - n, n, uah.get(l.id())));
        }
        long netTotal = sum(net);
        return new Invoice(List.copyOf(out), goods, netTotal, charged, netTotal + charged, difference, total,
                uah.isEmpty() ? null : sum(uah), Set.copyOf(problems));
    }

    /** A line whose printed unit price and printed sum disagree is not read right: neither of the two is taken. */
    public static boolean lineAdds(long unitMinor, int qty, long lineMinor) {
        return Math.multiplyExact(unitMinor, (long) qty) == lineMinor;
    }

    /** Retail of a new product: purchase × rate × 2, rounded to 10 ₴, never below 10 ₴. */
    public static long suggestedPriceMinor(long netMinor, int qty, BigDecimal rate) {
        return BigDecimal.valueOf(netMinor).multiply(rate).multiply(BigDecimal.valueOf(2))
                .divide(BigDecimal.valueOf(1000L * qty), 0, RoundingMode.HALF_UP)
                .max(BigDecimal.ONE).longValueExact() * 1000;
    }

    private static Total total(Long difference, List<Line> lines) {
        if (difference == null) {
            return Total.MISSING;
        }
        if (difference == 0) {
            return Total.EXACT;
        }
        long units = lines.stream().mapToLong(Line::qty).sum();
        return Math.abs(difference) <= Math.max(ROUNDING_FLOOR, units) ? Total.ROUNDED : Total.DIFFERENT;
    }

    /** The supplier's rounding goes to the lines, so that they add up to what was paid. */
    private static boolean round(Map<Long, Long> net, long difference) {
        if (difference < 0) {
            return take(net, Set.of(), -difference);
        }
        if (sum(net) == 0) {
            return false;
        }
        BatchCost.split(difference, net).forEach((id, part) -> net.merge(id, part, Long::sum));
        return true;
    }

    private static boolean take(Map<Long, Long> net, Set<Long> lineIds, long amount) {
        Map<Long, Long> weights = new HashMap<>();
        net.forEach((id, value) -> {
            if (value > 0 && (lineIds.isEmpty() || lineIds.contains(id))) {
                weights.put(id, value);
            }
        });
        if (amount > sum(weights)) {
            return false;
        }
        BatchCost.split(amount, weights).forEach((id, part) -> net.merge(id, -part, Long::sum));
        return true;
    }

    /** The whole document is converted once; the lines take their shares of that sum. */
    private static Map<Long, Long> uah(Map<Long, Long> net, BigDecimal rate) {
        Map<Long, Long> out = new HashMap<>();
        net.keySet().forEach(id -> out.put(id, 0L));
        out.putAll(BatchCost.split(BatchCost.toUah(sum(net), rate), net));
        return out;
    }

    private static long sum(Map<Long, Long> m) {
        return m.values().stream().mapToLong(Long::longValue).reduce(0, Math::addExact);
    }
}
