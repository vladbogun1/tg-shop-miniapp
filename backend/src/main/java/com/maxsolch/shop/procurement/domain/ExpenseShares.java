package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;

/**
 * How the expenses of a supply lie on its units. An expense is spread over everything it was paid for, also over the units that are
 * still on the way: the first box does not carry the freight of the second one. What has come gets its share to the kopeck; the rest
 * waits for the next box, and the cost stays preliminary.
 */
public final class ExpenseShares {

    /**
     * One row of the accounting, or the units of a line that are still expected.
     *
     * @param receiptId  null — on the way
     * @param valueMinor purchase of all the units, UAH
     */
    public record Portion(long lineId, Long receiptId, int qty, long valueMinor, Integer weightG) {
    }

    /**
     * What an expense was paid for and how it is divided; kept with the expense.
     *
     * @param lines   only these lines; empty — the whole supply
     * @param weights MANUAL: how much each line carries, any unit
     */
    public record Spread(int schemaVersion, Allocation method, Set<Long> lines, Map<Long, Long> weights) {
        public static final Spread BY_VALUE = new Spread(1, Allocation.BY_VALUE, Set.of(), Map.of());

        public Spread {
            method = method == null ? Allocation.BY_VALUE : method;
            lines = lines == null ? Set.of() : Set.copyOf(lines);
            weights = weights == null ? Map.of() : Map.copyOf(weights);
        }
    }

    public record Expense(long uahMinor, Spread spread) {
    }

    private ExpenseShares() {
    }

    /** The share of every receipt, by its id. */
    public static Map<Long, Long> of(List<Expense> expenses, List<Portion> parts) {
        Map<Long, Long> out = new HashMap<>();
        parts.stream().filter(p -> p.receiptId() != null).forEach(p -> out.put(p.receiptId(), 0L));
        for (Expense e : expenses) {
            Spread s = e.spread();
            List<Portion> own = parts.stream().filter(p -> p.qty() > 0 && (s.lines().isEmpty() || s.lines().contains(p.lineId()))).toList();
            Map<Long, Long> shares = s.method() == Allocation.MANUAL ? byLines(e.uahMinor(), s.weights(), own)
                    : split(e.uahMinor(), own.size(), weights(s.method(), own));
            shares.forEach((i, minor) -> {
                Long receipt = own.get(i.intValue()).receiptId();
                if (receipt != null) {
                    out.merge(receipt, minor, Long::sum);
                }
            });
        }
        return out;
    }

    /** By weight only when everything is weighed; by nothing at all — by units. */
    private static IntFunction<Long> weights(Allocation method, List<Portion> own) {
        Allocation real = method == Allocation.BY_WEIGHT && own.stream().anyMatch(p -> p.weightG() == null) ? Allocation.BY_VALUE : method;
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
