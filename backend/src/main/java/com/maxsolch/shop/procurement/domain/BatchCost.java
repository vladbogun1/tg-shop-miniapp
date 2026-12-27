package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.util.Money;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cost per unit of a batch's lines (docs/PREORDERS-PLAN.md §5А.1), computed, never stored: purchase price ×
 * the batch rate plus the line's share of the expenses. Shares are split by largest remainder, so they add
 * up to the expenses to the kopeck. A line without a price, or a foreign currency without a rate, has an
 * unknown cost (null) rather than a wrong one.
 */
public final class BatchCost {

    public enum Allocation { BY_VALUE, BY_QTY, BY_WEIGHT, MANUAL }

    /** One batch line as the computation needs it; {@code qty} = arrived, or ordered before the arrival. */
    public record Line(long id, int qty, Long unitPriceFx, Integer weightG, Long manualExtraMinor) {
    }

    /** One expense: {@code lineId} null = the whole batch. */
    public record Expense(Long lineId, long amountMinor, String currency, BigDecimal fxRate) {
    }

    /**
     * @param purchaseUnitMinor UAH kopecks per unit at the batch rate (null = unknown)
     * @param extraLineMinor    the line's share of the expenses, whole line
     * @param extraUnitMinor    the same per unit
     * @param costUnitMinor     purchase + expenses per unit (null = unknown)
     */
    public record LineCost(long id, int qty, Long purchaseUnitMinor, Long purchaseLineMinor, long extraLineMinor,
                           long extraUnitMinor, Long costUnitMinor) {
    }

    /**
     * @param expensesMinor  all expenses in UAH (the ones with a known rate)
     * @param unassignedMinor expenses no line took (MANUAL shares that do not add up, or nothing arrived)
     * @param problems       why the result is incomplete, for the admin («нет курса», «нет цены у …»)
     */
    public record Result(List<LineCost> lines, long purchaseMinor, long expensesMinor, long unassignedMinor,
                         List<String> problems) {

        public Map<Long, LineCost> byLine() {
            Map<Long, LineCost> m = new HashMap<>();
            lines.forEach(l -> m.put(l.id(), l));
            return m;
        }
    }

    private BatchCost() {
    }

    public static Result compute(String currency, BigDecimal fxRate, Allocation allocation, List<Line> lines,
                                 List<Expense> expenses) {
        List<String> problems = new ArrayList<>();
        BigDecimal rate = rateOf(currency, fxRate);
        if (rate == null) {
            problems.add("нет курса " + currency);
        }
        Purchases purchases = purchases(lines, rate, problems);
        Expenses spent = expenses(lines, expenses, problems);
        Shares shares = allocation == Allocation.MANUAL
                ? manualShares(lines, spent.pool(), problems)
                : weightedShares(allocation, lines, purchases.line(), spent.pool(), problems);

        List<LineCost> out = new ArrayList<>();
        for (Line l : lines) {
            long extra = shares.share().getOrDefault(l.id(), 0L) + spent.direct().getOrDefault(l.id(), 0L);
            Long pu = purchases.unit().get(l.id());
            Long pl = purchases.line().get(l.id());
            // A lot keeps one cost per unit, so the line total (purchase + extra) is divided once: qty × cost is off
            // by at most half a kopeck per unit. (Rounding the purchase and the extra apart added up to a kopeck.)
            Long costUnit = pu == null ? null : l.qty() > 0 ? Money.quotient(pl + extra, l.qty()) : pu;
            long extraUnit = costUnit != null ? costUnit - pu : l.qty() > 0 ? Money.quotient(extra, l.qty()) : 0;
            out.add(new LineCost(l.id(), l.qty(), pu, pl, extra, extraUnit, costUnit));
        }
        return new Result(out, purchases.total(), spent.total(), shares.unassigned() + spent.lost(), problems);
    }

    /** Purchase in UAH per unit and per line (only lines with a price, and only when the rate is known). */
    private record Purchases(Map<Long, Long> unit, Map<Long, Long> line, long total) {
    }

    private static Purchases purchases(List<Line> lines, BigDecimal rate, List<String> problems) {
        Map<Long, Long> purchaseUnit = new HashMap<>();
        Map<Long, Long> purchaseLine = new HashMap<>();
        long purchaseTotal = 0;
        for (Line l : lines) {
            if (l.unitPriceFx() == null) {
                problems.add("нет закупочной цены у позиции " + l.id());
                continue;
            }
            if (rate == null) {
                continue;
            }
            long unit;
            long line;
            try {
                unit = toUah(l.unitPriceFx(), rate);
                line = toUah(Math.multiplyExact(l.unitPriceFx(), (long) l.qty()), rate);
            } catch (ArithmeticException e) {
                problems.add("сумма закупки слишком велика у позиции " + l.id());
                continue;
            }
            purchaseUnit.put(l.id(), unit);
            purchaseLine.put(l.id(), line);
            purchaseTotal += line;
        }
        return new Purchases(purchaseUnit, purchaseLine, purchaseTotal);
    }

    /** Expenses in UAH: per line, and the pool shared by the whole batch. */
    private record Expenses(Map<Long, Long> direct, long pool, long lost, long total) {
    }

    /**
     * {@code lost}: direct expenses of a line that arrived 0 units — there is no unit to carry them, so they stay in
     * the unassigned sum (with a problem for the admin) instead of vanishing or silently moving to other products.
     */
    private static Expenses expenses(List<Line> lines, List<Expense> expenses, List<String> problems) {
        Map<Long, Long> direct = new HashMap<>();
        Map<Long, Line> byId = new HashMap<>();
        lines.forEach(l -> byId.put(l.id(), l));
        long pool = 0;
        long lost = 0;
        long expensesTotal = 0;
        for (Expense e : expenses) {
            BigDecimal r = rateOf(e.currency(), e.fxRate());
            if (r == null) {
                problems.add("нет курса у расхода в " + e.currency());
                continue;
            }
            long uah = toUah(e.amountMinor(), r);
            expensesTotal += uah;
            Line line = e.lineId() == null ? null : byId.get(e.lineId());
            if (line == null) {
                pool += uah;
            } else if (line.qty() > 0) {
                direct.merge(e.lineId(), uah, Long::sum);
            } else {
                lost += uah;
                problems.add("расход на позицию " + line.id() + ", которой пришло 0 шт, не распределён");
            }
        }
        return new Expenses(direct, pool, lost, expensesTotal);
    }

    /** Each line's share of the pool, and what of the pool no line took. */
    private record Shares(Map<Long, Long> share, long unassigned) {
    }

    private static Shares manualShares(List<Line> lines, long pool, List<String> problems) {
        Map<Long, Long> share = new HashMap<>();
        long typed = 0;
        for (Line l : lines) {
            long m = l.manualExtraMinor() == null ? 0 : l.manualExtraMinor();
            share.put(l.id(), m);
            typed += m;
        }
        long unassigned = pool - typed;
        if (unassigned != 0) {
            problems.add("вручную распределено не всё: разница " + unassigned / 100 + " ₴");
        }
        return new Shares(share, unassigned);
    }

    private static Shares weightedShares(Allocation allocation, List<Line> lines, Map<Long, Long> purchaseLine,
                                         long pool, List<String> problems) {
        Map<Long, Long> share = new HashMap<>();
        long unassigned = 0;
        Map<Long, Long> weights = new HashMap<>();
        for (Line l : lines) {
            long w = switch (allocation) {
                case BY_VALUE -> purchaseLine.getOrDefault(l.id(), 0L);
                case BY_QTY -> l.qty();
                case BY_WEIGHT -> l.weightG() == null ? 0 : (long) l.weightG() * l.qty();
                case MANUAL -> 0;
            };
            if (allocation == Allocation.BY_WEIGHT && l.weightG() == null && l.qty() > 0) {
                problems.add("нет веса у позиции " + l.id());
            }
            weights.put(l.id(), Math.max(0, w));
        }
        if (weights.values().stream().mapToLong(Long::longValue).sum() == 0) {
            // nothing to weigh by (no prices yet, nothing arrived): fall back to units
            lines.forEach(l -> weights.put(l.id(), (long) Math.max(0, l.qty())));
        }
        Map<Long, Long> split = split(pool, weights);
        share.putAll(split);
        if (split.isEmpty()) {
            unassigned = pool;
        }
        return new Shares(share, unassigned);
    }

    /** UAH per unit of the currency; UAH itself is 1. */
    public static BigDecimal rateOf(String currency, BigDecimal fxRate) {
        if (currency == null || "UAH".equalsIgnoreCase(currency)) {
            return BigDecimal.ONE;
        }
        return fxRate == null || fxRate.signum() <= 0 ? null : fxRate;
    }

    /** Minor units of a currency × rate = UAH kopecks. */
    public static long toUah(long minor, BigDecimal rate) {
        return Money.convert(minor, rate);
    }

    /**
     * {@code total} split by {@code weights}, largest remainder: the parts add up to {@code total} exactly. Equal
     * remainders go to the smaller id. Whole numbers only: a remainder is compared exactly, however big the sums are.
     */
    public static Map<Long, Long> split(long total, Map<Long, Long> weights) {
        BigInteger sum = weights.values().stream().map(BigInteger::valueOf).reduce(BigInteger.ZERO, BigInteger::add);
        Map<Long, Long> out = new HashMap<>();
        if (sum.signum() <= 0) {
            return out;
        }
        Map<Long, BigInteger> rest = new HashMap<>();
        long left = total;
        for (Map.Entry<Long, Long> w : weights.entrySet()) {
            BigInteger exact = BigInteger.valueOf(total).multiply(BigInteger.valueOf(w.getValue()));
            BigInteger remainder = exact.mod(sum);                               // never negative: a floor division
            long floor = exact.subtract(remainder).divide(sum).longValueExact();
            out.put(w.getKey(), floor);
            left -= floor;
            if (remainder.signum() > 0) {
                rest.put(w.getKey(), remainder);
            }
        }
        // left < the number of non-zero remainders: they add up to left × sum
        rest.entrySet().stream()
                .sorted(Map.Entry.<Long, BigInteger>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(left).forEach(r -> out.merge(r.getKey(), 1L, Long::sum));
        return out;
    }
}
