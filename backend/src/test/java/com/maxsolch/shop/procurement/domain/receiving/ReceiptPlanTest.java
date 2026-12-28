package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Count;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Units;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

class ReceiptPlanTest {

    private static Expected line(long id, String goods, int ordered, long net, Units... taken) {
        return new Expected(id, goods, (int) id, ordered, 0, net, List.of(taken));
    }

    private static Count count(String goods, Integer counted, Integer again, int damaged) {
        return new Count(goods, counted, again, damaged, null);
    }

    private static Row only(ReceiptPlan p) {
        assertThat(p.rows()).hasSize(1);
        return p.rows().getFirst();
    }

    /** The table of the plan: five are ordered. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            // counted, again, broken, finished | state, accepted, broken in the order, extra, extra broken, waiting, complete
            "5, -, 0, false, READY,    5, 0, 0, 0, 0, true",
            "3, -, 0, false, READY,    3, 0, 0, 0, 2, true",
            "0, -, 0, false, READY,    0, 0, 0, 0, 5, true",
            "7, -, 0, false, RECOUNT,  0, 0, 0, 0, 5, true",
            "7, 7, 0, false, READY,    5, 0, 2, 0, 0, true",
            "7, 6, 0, false, DISPUTED, 0, 0, 0, 0, 5, true",
            "7, 5, 0, true,  DISPUTED, 0, 0, 0, 0, 5, true",
            "-, -, 0, false, COUNT,    0, 0, 0, 0, 5, false",
            "-, -, 0, true,  READY,    0, 0, 0, 0, 5, true",
            "5, -, 1, false, READY,    4, 1, 0, 0, 0, true",
            "3, -, 3, false, READY,    0, 3, 0, 0, 2, true",
            "7, 7, 1, false, READY,    5, 0, 1, 1, 0, true",
            "6, 6, 2, false, READY,    4, 1, 0, 1, 0, true"})
    void fiveOrdered(Integer counted, Integer again, int broken, boolean finished, State state, int accepted, int damaged, int extra, int extraDamaged,
                     int waiting, boolean complete) {
        ReceiptPlan p = ReceiptPlan.of(List.of(line(1, "a", 5, 500)), List.of(count("a", counted, again, broken)), finished);
        Row r = only(p);
        assertThat(tuple(r.state(), r.accepted(), r.damaged(), r.extra(), r.extraDamaged(), r.waiting(), p.complete()))
                .isEqualTo(tuple(state, accepted, damaged, extra, extraDamaged, waiting, complete));
    }

    @Test
    void anotherThingInTheBoxIsPutAsideAndTheOrderedOneIsStillExpected() {
        ReceiptPlan p = ReceiptPlan.of(List.of(line(1, "white", 2, 99_324)), List.of(count("black", 1, 1, 0)), true);
        assertThat(p.rows()).extracting(Row::goods, Row::accepted, Row::extra, Row::waiting).containsExactly(tuple("white", 0, 0, 2), tuple("black", 0, 1, 0));
    }

    @Test
    void aDisputeHoldsUpOnlyItsOwnGoods() {
        ReceiptPlan p = ReceiptPlan.of(List.of(line(1, "a", 5, 500), line(2, "b", 2, 200)), List.of(count("a", 7, 6, 0), count("b", 2, null, 0)), false);
        assertThat(p.rows()).extracting(Row::accepted).containsExactly(0, 2);
    }

    @Test
    void theSameGoodsBoughtAtTwoPricesKeepBoth() {
        List<Expected> lines = List.of(line(1, "a", 1, 10_000), line(2, "a", 1, 12_000));
        assertThat(only(ReceiptPlan.of(lines, List.of(count("a", 2, null, 0)), false)).receipts())
                .containsExactly(new Receipt(1, 1, 1, 10_000, false), new Receipt(2, 1, 1, 12_000, false));
        assertThat(only(ReceiptPlan.of(lines, List.of(count("a", 1, null, 0)), false)).receipts()).extracting(Receipt::lineId).containsExactly(1L);
        assertThat(only(ReceiptPlan.of(lines, List.of(new Count("a", 1, null, 0, Map.of(2L, 1))), false)).receipts()).extracting(Receipt::lineId)
                .containsExactly(2L);
    }

    @Test
    void theNumbersOfUnitsAreFilledFromTheLowestFreeAndClosedOnesAreTakenOffTheEnd() {
        Expected gap = new Expected(1, "a", 1, 7, 1, 70_003, List.of(new Units(2, 2)));
        assertThat(only(ReceiptPlan.of(List.of(gap), List.of(count("a", 4, null, 1)), false)).receipts()).containsExactly(
                new Receipt(1, 1, 1, 10_001, false), new Receipt(1, 4, 2, 10_000, false), new Receipt(1, 6, 1, 10_000, true));
    }

    @Test
    void howeverTheBoxesAreSplitTheUnitsCostWhatTheLineCosts() {
        Random random = new Random(48);
        for (int n = 0; n < 500; n++) {
            int ordered = 1 + random.nextInt(12);
            long net = random.nextInt(1_000_000);
            List<Units> taken = new ArrayList<>();
            long sum = 0;
            int got = 0;
            while (got < ordered) {
                int now = 1 + random.nextInt(ordered - got);
                Row r = only(ReceiptPlan.of(List.of(line(1, "a", ordered, net, taken.toArray(Units[]::new))),
                        List.of(count("a", now, null, random.nextInt(now + 1))), false));
                sum += r.receipts().stream().mapToLong(x -> x.unitMinor() * x.qty()).sum();
                r.receipts().forEach(x -> taken.add(new Units(x.unitFrom(), x.qty())));
                got += now;
                assertThat(r.waiting()).isEqualTo(ordered - got);
            }
            assertThat(sum).isEqualTo(net);
        }
    }

    @Test
    void anImpossibleCountIsRefused() {
        assertThatThrownBy(() -> count("a", 2, null, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> count("a", null, null, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReceiptPlan.of(List.of(), List.of(count("a", 1, null, 0), count("a", 1, null, 0)), false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
