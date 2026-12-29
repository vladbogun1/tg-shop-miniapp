package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.ExpenseBasis.Basis;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostAction;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostTerms;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.BatchLimits;
import com.maxsolch.shop.procurement.domain.CostSheet;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Expense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.SupplyError;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The expenses of a supply as they are and as a command would make them, each with its calculation. The preview shows it, the command
 * writes the same one. Changes nothing.
 *
 * @param row    of the expense in question among the expenses there are; -1 — a new one or none
 * @param place  of it among those of {@code after}; -1 — none
 * @param grams  of one unit, by line: what a person weighed for it
 */
record SupplyCostPlan(CostSheet before, CostSheet after, List<Spent> spent, int row, int place, Map<Long, Integer> grams) {

    static final Set<String> CURRENCIES = Set.of("UAH", "USD", "EUR", "CNY", "PLN");
    private static final Set<BatchExpense.Kind> TRANSPORT = Set.of(BatchExpense.Kind.FREIGHT, BatchExpense.Kind.CUSTOMS, BatchExpense.Kind.BROKER,
            BatchExpense.Kind.DOMESTIC);
    private static final int NOTE_MOST = 500;
    private static final long GRAMS_MOST = 100_000;

    /** @param rate null — UAH, or not known */
    record Spent(BatchExpense.Kind kind, long amountMinor, String currency, BigDecimal rate, LocalDate spentOn, String note, Spread spread, boolean charge) {

        static Spent of(BatchExpense e, Spread spread) {
            return new Spent(BatchExpense.Kind.valueOf(e.getKind()), e.getAmountMinor(), e.getCurrency(), e.getFxRate(), e.getSpentOn(), e.getNote(), spread,
                    e.getSupplySourceKey() != null);
        }

        Expense expense() {
            BigDecimal r = BatchCost.rateOf(currency, rate);
            return r == null ? null : new Expense(BatchCost.toUah(amountMinor, r), spread);
        }

        /** The bill of the delivery to us; what the supplier took on the order itself is not it. */
        boolean bill() {
            return kind == BatchExpense.Kind.FREIGHT && amountMinor > 0 && !charge;
        }

        boolean sameSum(Spent o) {
            return kind == o.kind && amountMinor == o.amountMinor && currency.equals(o.currency);
        }

        private boolean sameTerms(Spent o) {
            return sameSum(o) && Objects.equals(note, o.note) && Objects.equals(spentOn, o.spentOn)
                    && (rate == null ? o.rate == null : o.rate != null && rate.compareTo(o.rate) == 0);
        }
    }

    static SupplyCostPlan of(Basis b, SupplyCostCommand c) {
        List<Spent> now = IntStream.range(0, b.expenses().size()).mapToObj(i -> Spent.of(b.expenses().get(i), b.spreads().get(i))).toList();
        CostSheet before = sheet(b.goods(), now);
        if (c == null || c.action() == SupplyCostAction.CLOSE || c.action() == SupplyCostAction.OPEN) {
            return new SupplyCostPlan(before, before, now, -1, -1, Map.of());
        }
        int row = c.action() == SupplyCostAction.ADD ? -1 : place(b, c.expenseId());
        List<Spent> next = new ArrayList<>(now);
        if (c.action() == SupplyCostAction.REMOVE) {
            requireFree(b, now, row);
            next.remove(row);
            return new SupplyCostPlan(before, sheet(b.goods(), next), next, row, -1, Map.of());
        }
        if (c.terms() == null) {
            throw invalid();
        }
        Map<Long, Integer> grams = grams(c.terms(), lines(b));
        List<CostSheet.Good> goods = CostSheet.weighed(b.goods(), grams);
        Spent asked = asked(b, now, row, c.terms(), goods);
        if (row < 0) {
            next.add(asked);
        } else {
            next.set(row, asked);
        }
        return new SupplyCostPlan(before, sheet(goods, next), next, row, row < 0 ? next.size() - 1 : row, grams);
    }

    /** The same sum for the same thing is there already. */
    boolean duplicate() {
        return place >= 0 && IntStream.range(0, spent.size()).anyMatch(i -> i != place && spent.get(i).sameSum(spent.get(place)));
    }

    /** null — the command is not about one expense that stays. */
    Spent asked() {
        return place < 0 ? null : spent.get(place);
    }

    private static CostSheet sheet(List<CostSheet.Good> goods, List<Spent> all) {
        return CostSheet.of(goods, all.stream().map(Spent::expense).toList());
    }

    private static int place(Basis b, String id) {
        return IntStream.range(0, b.expenses().size()).filter(i -> String.valueOf(b.expenses().get(i).getId()).equals(id)).findFirst()
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.EXPENSE_GONE));
    }

    private static void requireFree(Basis b, List<Spent> now, int row) {
        if (now.get(row).charge()) {
            throw new DomainException.Conflict(SupplyError.FIELD_LOCKED);
        }
        Long id = b.expenses().get(row).getId();
        if (now.stream().anyMatch(x -> id.equals(x.spread().compensates()))) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
    }

    private static Spent asked(Basis b, List<Spent> now, int row, SupplyCostTerms t, List<CostSheet.Good> goods) {
        if (t.kind() == null) {
            throw invalid();
        }
        long amount = BatchLimits.expense(t.amountMinor());
        String currency = t.currency() == null ? "UAH" : t.currency();
        if (!CURRENCIES.contains(currency)) {
            throw invalid();
        }
        String note = t.note() == null || t.note().isBlank() ? null : t.note().strip();
        if (note != null && note.length() > NOTE_MOST) {
            throw invalid();
        }
        Integer base = t.compensates() == null ? null : place(b, t.compensates());
        if (base != null ? amount > 0 || base == row || now.get(base).amountMinor() < 0 : amount < 0 && note == null) {
            throw invalid();
        }
        Spent old = row < 0 ? null : now.get(row);
        Spent next = new Spent(t.kind(), amount, currency, rate(currency, t.rate()), t.spentOn(), note, null, old != null && old.charge());
        if (next.charge() && !next.sameTerms(old)) {
            throw new DomainException.Conflict(SupplyError.FIELD_LOCKED);
        }
        Spread like = old != null ? old.spread() : base != null ? now.get(base).spread() : null;
        Spread s = spread(t, amount, like, goods);
        return new Spent(next.kind, amount, currency, next.rate, next.spentOn, note,
                new Spread(s.schemaVersion(), s.method(), s.lines(), s.weights(), s.document(), base == null ? null : b.expenses().get(base).getId()), next.charge);
    }

    /** null — UAH, or nothing was typed. */
    static BigDecimal rate(String currency, String text) {
        if ("UAH".equals(currency) || text == null || text.isBlank()) {
            return null;
        }
        try {
            BigDecimal r = new BigDecimal(text.strip().replace(',', '.'));
            if (r.stripTrailingZeros().scale() > 4) {
                throw invalid();
            }
            return BatchLimits.rate(r);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    /** @param like the way it was divided, or the way of what it gives back; null — a new one */
    private static Spread spread(SupplyCostTerms t, long amount, Spread like, List<CostSheet.Good> goods) {
        Set<Long> all = goods.stream().map(g -> g.portion().lineId()).collect(Collectors.toSet());
        if (t.method() == Allocation.MANUAL) {
            return manual(t, amount, all);
        }
        Set<Long> only = t.lineIds() == null ? Set.of() : t.lineIds().stream().map(x -> line(x, all)).collect(Collectors.toSet());
        if (t.method() == null && only.isEmpty() && like != null) {
            return requireTotal(like, amount);
        }
        Allocation method = t.method();
        if (method == null) {
            List<Portion> own = goods.stream().map(CostSheet.Good::portion).filter(p -> only.isEmpty() || only.contains(p.lineId())).toList();
            method = TRANSPORT.contains(t.kind()) && !own.isEmpty() && own.stream().allMatch(p -> p.weightG() != null) ? Allocation.BY_WEIGHT : Allocation.BY_VALUE;
        }
        return new Spread(1, method, only, Map.of(), only.isEmpty() && like != null ? like.document() : null, null);
    }

    /** Shares typed for one sum do not fit another one. */
    private static Spread requireTotal(Spread like, long amount) {
        if (like.method() == Allocation.MANUAL && like.weights().values().stream().mapToLong(Long::longValue).sum() != Math.abs(amount)) {
            throw new DomainException.BadRequest(SupplyError.UNALLOCATED);
        }
        return like;
    }

    private static Spread manual(SupplyCostTerms t, long amount, Set<Long> all) {
        Map<Long, Long> parts = new HashMap<>();
        Objects.requireNonNullElse(t.parts(), Map.<String, Long>of()).forEach((k, v) -> {
            if (v == null || v < 0 || v > BatchLimits.MAX_MINOR) {
                throw invalid();
            }
            if (v > 0) {
                parts.put(line(k, all), v);
            }
        });
        if (parts.values().stream().mapToLong(Long::longValue).sum() != Math.abs(amount)) {
            throw new DomainException.BadRequest(SupplyError.UNALLOCATED);
        }
        return new Spread(1, Allocation.MANUAL, parts.keySet(), parts, null, null);
    }

    private static Map<Long, Integer> grams(SupplyCostTerms t, Set<Long> all) {
        Map<Long, Integer> out = new HashMap<>();
        if (t.method() == Allocation.BY_WEIGHT && t.parts() != null) {
            t.parts().forEach((k, v) -> {
                if (v == null || v < 1 || v > GRAMS_MOST) {
                    throw invalid();
                }
                out.put(line(k, all), v.intValue());
            });
        }
        return out;
    }

    private static Set<Long> lines(Basis b) {
        return b.parts().stream().map(Portion::lineId).collect(Collectors.toSet());
    }

    private static Long line(String id, Set<Long> all) {
        return all.stream().filter(x -> String.valueOf(x).equals(id)).findFirst().orElseThrow(SupplyCostPlan::invalid);
    }

    private static DomainException invalid() {
        return new DomainException.BadRequest(SupplyError.VALIDATION);
    }
}
