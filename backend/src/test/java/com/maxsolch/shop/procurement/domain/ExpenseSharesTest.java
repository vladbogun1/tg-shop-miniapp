package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Expense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ExpenseSharesTest {

    private static Portion came(long line, long receipt, int qty, long value) {
        return new Portion(line, line * 10, receipt, qty, value, null);
    }

    private static Portion coming(long line, int qty, long value) {
        return new Portion(line, line * 10, null, qty, value, null);
    }

    private static Expense paid(long minor, Allocation method, Set<Long> lines, Map<Long, Long> weights) {
        return new Expense(minor, Spread.of(method, lines, weights));
    }

    private static Expense paid(long minor, Allocation method) {
        return paid(minor, method, Set.of(), Map.of());
    }

    @Test
    void theFirstBoxDoesNotCarryTheFreightOfTheSecond() {
        List<Expense> freight = List.of(paid(96_000, Allocation.BY_QTY));

        assertThat(ExpenseShares.of(freight, List.of(came(1, 11, 10, 1), coming(1, 6, 1)))).containsExactly(Map.entry(11L, 60_000L));
        assertThat(ExpenseShares.of(freight, List.of(came(1, 11, 10, 1), came(1, 12, 6, 1)))).containsOnly(Map.entry(11L, 60_000L), Map.entry(12L, 36_000L));
        assertThat(ExpenseShares.of(freight, List.of(came(1, 11, 10, 1)))).as("the rest was given up").containsExactly(Map.entry(11L, 96_000L));
    }

    @Test
    void whatWasPaidWithAnOrderLiesOnItsGoodsAndIsLeftWhenTheyAreGone() {
        Expense charge = new Expense(900, Spread.ofDocument(10));

        assertThat(ExpenseShares.lay(charge, List.of(came(1, 11, 1, 100), coming(1, 2, 200), came(2, 12, 1, 100))).shares()).containsExactly(300L, 600L, 0L);
        assertThat(ExpenseShares.lay(charge, List.of(came(2, 12, 1, 100)))).satisfies(x -> {
            assertThat(x.shares()).containsExactly(0L);
            assertThat(x.left()).isEqualTo(900);
        });
    }

    @Test
    void sharesAddUpToTheKopeckAlsoForACompensation() {
        List<Portion> three = List.of(came(1, 11, 1, 100), came(2, 12, 1, 100), came(3, 13, 1, 100));

        for (long sum : new long[]{10_000, 1, -10_000, -1}) {
            assertThat(ExpenseShares.of(List.of(paid(sum, Allocation.BY_VALUE)), three).values().stream().mapToLong(x -> x).sum()).isEqualTo(sum);
        }
    }

    @Test
    void anExpenseOfOneLineStaysOnItAndIsLostWithItRatherThanMoved() {
        Expense own = paid(500, Allocation.BY_QTY, Set.of(2L), Map.of());

        assertThat(ExpenseShares.of(List.of(own), List.of(came(1, 11, 1, 100), came(2, 12, 1, 100), coming(2, 1, 100))))
                .containsOnly(Map.entry(11L, 0L), Map.entry(12L, 250L));
        assertThat(ExpenseShares.of(List.of(own), List.of(came(1, 11, 1, 100)))).containsExactly(Map.entry(11L, 0L));
    }

    @Test
    void whatAPersonGaveALineDoesNotDependOnHowMuchOfItHasCome() {
        Expense e = paid(1_000, Allocation.MANUAL, Set.of(), Map.of(1L, 7L, 2L, 3L));

        assertThat(ExpenseShares.of(List.of(e), List.of(came(1, 11, 1, 5), coming(1, 1, 5), came(2, 12, 1, 5)))).containsOnly(Map.entry(11L, 350L), Map.entry(12L, 300L));
        assertThat(ExpenseShares.of(List.of(paid(1_000, Allocation.MANUAL)), List.of(came(1, 11, 1, 5), came(2, 12, 3, 5))))
                .as("nothing was given").containsOnly(Map.entry(11L, 250L), Map.entry(12L, 750L));
    }

    @Test
    void byWeightOnlyWhenEverythingIsWeighedAndByUnitsWhenThereIsNothingToGoBy() {
        Portion heavy = new Portion(1, 10L, 11L, 1, 100, 900);
        Portion light = new Portion(2, 20L, 12L, 1, 300, 100);

        assertThat(ExpenseShares.of(List.of(paid(1_000, Allocation.BY_WEIGHT)), List.of(heavy, light))).containsOnly(Map.entry(11L, 900L), Map.entry(12L, 100L));
        assertThat(ExpenseShares.of(List.of(paid(1_000, Allocation.BY_WEIGHT)), List.of(heavy, came(2, 12, 1, 300)))).containsOnly(Map.entry(11L, 250L), Map.entry(12L, 750L));
        assertThat(ExpenseShares.of(List.of(paid(1_000, Allocation.BY_VALUE)), List.of(came(1, 11, 1, 0), came(2, 12, 3, 0)))).containsOnly(Map.entry(11L, 250L), Map.entry(12L, 750L));
    }
}
