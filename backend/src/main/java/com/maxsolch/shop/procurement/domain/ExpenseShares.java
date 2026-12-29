package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

/**
 * How the expenses of a supply lie on its units. An expense is spread over everything it was paid for, also over the units that are
 * still on the way: the first box does not carry the freight of the second one. What has come gets its share to the kopeck; the rest
 * waits for the next box, and the cost stays preliminary.
 */
public final class ExpenseShares {

    /**
     * One row of the accounting, or the units of a line that are still expected.
     *
     * @param documentId the order the line was bought with; null — not known
     * @param receiptId  null — on the way
     * @param valueMinor purchase of all the units, UAH
     */
    public record Portion(long lineId, Long documentId, Long receiptId, int qty, long valueMinor, Integer weightG) {
    }

    /**
     * What an expense was paid for and how it is divided; kept with the expense.
     *
     * @param lines       only these lines; empty — the whole supply
     * @param weights     MANUAL: how much each line carries, any unit
     * @param document    only the goods of this order, however its lines are divided later; null — see {@code lines}
     * @param compensates the expense this one gives back
     */
    public record Spread(int schemaVersion, Allocation method, Set<Long> lines, Map<Long, Long> weights, Long document, Long compensates) {
        public static final Spread BY_VALUE = of(Allocation.BY_VALUE, Set.of(), Map.of());

        public Spread {
            method = method == null ? Allocation.BY_VALUE : method;
            lines = lines == null ? Set.of() : Set.copyOf(lines);
            weights = weights == null ? Map.of() : Map.copyOf(weights);
        }

        public static Spread of(Allocation method, Set<Long> lines, Map<Long, Long> weights) {
            return new Spread(1, method, lines, weights, null, null);
        }

        /** By value over the goods of one order. */
        public static Spread ofDocument(long document) {
            return new Spread(1, Allocation.BY_VALUE, Set.of(), Map.of(), document, null);
        }

        /** Paid for everything there is: what comes under the supply later would carry it too. */
        public boolean whole() {
            return document == null && lines.isEmpty();
        }

        public Spread only(Set<Long> these) {
            return new Spread(schemaVersion, method, these, weights, document, compensates);
        }

        boolean covers(Portion p) {
            return p.qty() > 0 && (document != null ? document.equals(p.documentId()) : lines.isEmpty() || lines.contains(p.lineId()));
        }
    }

    public record Expense(long uahMinor, Spread spread) {
    }

    /**
     * One expense on the portions.
     *
     * @param method how it was really divided: by weight only when everything is weighed
     * @param shares of every portion, in their order
     * @param left   what no portion took: nothing it was paid for is there any more
     */
    public record Laid(Allocation method, List<Long> shares, long left) {
    }

    private ExpenseShares() {
    }

    public static Laid lay(Expense e, List<Portion> parts) {
        Spread s = e.spread();
        List<Integer> places = IntStream.range(0, parts.size()).filter(i -> s.covers(parts.get(i))).boxed().toList();
        List<Portion> own = places.stream().map(parts::get).toList();
        Allocation real = real(s.method(), own);
        Map<Long, Long> shares = real == Allocation.MANUAL ? byLines(e.uahMinor(), s.weights(), own) : split(e.uahMinor(), own.size(), weights(real, own));
        Long[] all = new Long[parts.size()];
        Arrays.fill(all, 0L);
        shares.forEach((i, minor) -> all[places.get(i.intValue())] = minor);
        return new Laid(real, List.of(all), own.isEmpty() ? e.uahMinor() : 0);
    }

    /** The share of every receipt, by its id. */
    public static Map<Long, Long> of(List<Expense> expenses, List<Portion> parts) {
        Map<Long, Long> out = new HashMap<>();
        parts.stream().filter(p -> p.receiptId() != null).forEach(p -> out.put(p.receiptId(), 0L));
        for (Expense e : expenses) {
            List<Long> shares = lay(e, parts).shares();
            for (int i = 0; i < parts.size(); i++) {
                Long receipt = parts.get(i).receiptId();
                if (receipt != null) {
                    out.merge(receipt, shares.get(i), Long::sum);
                }
            }
        }
        return out;
    }

    private static Allocation real(Allocation method, List<Portion> own) {
        return method == Allocation.BY_WEIGHT && own.stream().anyMatch(p -> p.weightG() == null) ? Allocation.BY_VALUE : method;
    }

    /** Where there is nothing to go by — by units. */
    private static IntFunction<Long> weights(Allocation real, List<Portion> own) {
        IntFunction<Long> by = i -> {
            Portion p = own.get(i);
            return switch (real) {
                case BY_VALUE -> Math.max(0, p.valueMinor());
                case BY_WEIGHT -> (long) p.weightG() * p.qty();
                case BY_QTY, MANUAL -> (long) p.qty();
            };
        };
        for (int i = 0; i < own.size(); i++) {
            if (by.apply(i) > 0) {
                return by;
            }
        }
        return i -> (long) own.get(i).qty();
    }

    /** The line carries what a person gave it, whatever part of it has come; within the line all units are equal. */
    private static Map<Long, Long> byLines(long total, Map<Long, Long> weights, List<Portion> own) {
        Map<Long, Long> lines = new TreeMap<>();
        own.forEach(p -> lines.put(p.lineId(), Math.max(0, weights.getOrDefault(p.lineId(), 0L))));
        if (lines.values().stream().allMatch(w -> w == 0)) {
            return split(total, own.size(), i -> (long) own.get(i).qty());
        }
        Map<Long, Long> out = new HashMap<>();
        BatchCost.split(total, lines).forEach((line, minor) -> split(minor, own.size(), i -> own.get(i).lineId() == line ? (long) own.get(i).qty() : 0L)
                .forEach((i, share) -> out.merge(i, share, Long::sum)));
        return out;
    }

    private static Map<Long, Long> split(long total, int size, IntFunction<Long> weight) {
        Map<Long, Long> weights = new TreeMap<>();
        for (int i = 0; i < size; i++) {
            weights.put((long) i, weight.apply(i));
        }
        return BatchCost.split(total, weights);
    }
}
