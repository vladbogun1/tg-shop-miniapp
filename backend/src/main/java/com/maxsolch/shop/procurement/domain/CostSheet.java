package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Expense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Laid;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;

import java.util.List;
import java.util.stream.IntStream;

/**
 * What everything of a supply costs with its expenses, kopeck to kopeck: the sum of {@code costs} and what is {@code left} is what was
 * paid. Hryvnias.
 *
 * @param laid of each expense, in their order; null — its rate is not known, it is not in the calculation
 */
public record CostSheet(List<Cost> costs, List<Laid> laid) {

    /**
     * @param priced  false — nobody knows what it was bought for
     * @param damaged paid for and lost
     */
    public record Good(Portion portion, boolean priced, boolean damaged) {

        Good weighing(Integer grams) {
            return grams == null ? this : new Good(new Portion(portion.lineId(), portion.documentId(), portion.receiptId(), portion.qty(), portion.valueMinor(), grams),
                    priced, damaged);
        }
    }

    public record Cost(Good good, long extraMinor) {

        public long totalMinor() {
            return good.portion().valueMinor() + extraMinor;
        }

        /** As a lot of it is valued; null — not known. */
        public Long unitMinor() {
            return !good.priced() || good.portion().qty() == 0 ? null : Money.quotient(totalMinor(), good.portion().qty());
        }
    }

    /** @param expenses null in the list — the rate is not known */
    public static CostSheet of(List<Good> goods, List<Expense> expenses) {
        List<Portion> parts = goods.stream().map(Good::portion).toList();
        List<Laid> laid = expenses.stream().map(e -> e == null ? null : ExpenseShares.lay(e, parts)).toList();
        return new CostSheet(IntStream.range(0, goods.size()).mapToObj(i -> new Cost(goods.get(i),
                laid.stream().filter(java.util.Objects::nonNull).mapToLong(x -> x.shares().get(i)).sum())).toList(), laid);
    }

    /** @param grams of one unit, by line; the others weigh what they did */
    public static List<Good> weighed(List<Good> goods, java.util.Map<Long, Integer> grams) {
        return goods.stream().map(g -> g.weighing(grams.get(g.portion().lineId()))).toList();
    }

    public long purchaseMinor() {
        return costs.stream().mapToLong(c -> c.good().portion().valueMinor()).sum();
    }

    public long extraMinor() {
        return costs.stream().mapToLong(Cost::extraMinor).sum();
    }

    /** No unit carries it. */
    public long leftMinor() {
        return laid.stream().filter(java.util.Objects::nonNull).mapToLong(Laid::left).sum();
    }

    public long lostMinor() {
        return costs.stream().filter(c -> c.good().damaged()).mapToLong(Cost::totalMinor).sum();
    }

    /** What whole kopecks of a unit do not show: at most half a kopeck on each. */
    public long roundingMinor() {
        return costs.stream().filter(c -> c.unitMinor() != null).mapToLong(c -> c.totalMinor() - c.unitMinor() * c.good().portion().qty()).sum();
    }

    public boolean belowZero() {
        return costs.stream().anyMatch(c -> c.unitMinor() != null && c.unitMinor() < 0);
    }
}
