package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Charge;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Discount;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Invoice;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Line;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.LineMoney;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Problem;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Total;
import com.maxsolch.shop.procurement.domain.evidence.PriceGuard.Purchase;
import com.maxsolch.shop.procurement.domain.evidence.PriceGuard.Reason;
import com.maxsolch.shop.procurement.domain.evidence.PriceGuard.Verdict;
import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts;
import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts.Group;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Money of a supplier document, the split over units and the strange-price check: to the kopeck. */
class InvoiceMoneyTest {

    private static final BigDecimal CNY = new BigDecimal("6.20");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

    @ParameterizedTest
    @CsvSource({"27536, 27536, EXACT", "27536, 27753, DIFFERENT", "27536, 27538, ROUNDED", "27536, 27533, ROUNDED", "27536, 27540, DIFFERENT"})
    void thePrintedTotalDecides(long line, long printed, Total total) {
        Invoice i = InvoiceMoney.calculate(List.of(new Line(1, 1, line)), List.of(), List.of(), printed, BigDecimal.ONE);

        assertThat(i.total()).isEqualTo(total);
        assertThat(i.differenceMinor()).isEqualTo(printed - line);
        assertThat(i.problems().contains(Problem.TOTAL_DIFFERS)).isEqualTo(total == Total.DIFFERENT);
        if (i.settled()) {
            assertThat(i.payableMinor()).isEqualTo(printed);
        }
    }

    @Test
    void aMissingTotalIsNotAMatch() {
        Invoice i = InvoiceMoney.calculate(List.of(new Line(1, 1, 100)), List.of(), List.of(), null, BigDecimal.ONE);

        assertThat(i.total()).isEqualTo(Total.MISSING);
        assertThat(i.differenceMinor()).isNull();
        assertThat(i.settled()).isTrue();
    }

    @Test
    void theOddKopeckOfACouponGoesToTheFirstLine() {
        Invoice i = InvoiceMoney.calculate(lines(100, 100, 100), List.of(coupon(1)), List.of(), 299L, BigDecimal.ONE);

        assertThat(i.lines()).extracting(LineMoney::discountMinor).containsExactly(1L, 0L, 0L);
        assertThat(i.total()).isEqualTo(Total.EXACT);
    }

    @Test
    void anIncludedCouponIsNotSubtractedAgainAndACouponOfOneLineStaysOnIt() {
        Invoice included = InvoiceMoney.calculate(lines(100, 100), List.of(new Discount("d", Set.of(), 50, true)), List.of(), 200L, BigDecimal.ONE);
        assertThat(included.netMinor()).isEqualTo(200);

        Invoice own = InvoiceMoney.calculate(lines(100, 100), List.of(new Discount("d", Set.of(2L), 50, false)), List.of(), 150L, BigDecimal.ONE);
        assertThat(own.lines()).extracting(LineMoney::netMinor).containsExactly(100L, 50L);
    }

    @Test
    void aCouponBiggerThanItsLinesStopsTheDocument() {
        Invoice i = InvoiceMoney.calculate(lines(100), List.of(coupon(110)), List.of(), null, BigDecimal.ONE);

        assertThat(i.problems()).containsExactly(Problem.DISCOUNT_OVER_LINES);
    }

    @Test
    void aBigCouponAndDeliveryInYuan() {
        Invoice i = InvoiceMoney.calculate(lines(100_000, 109_400), List.of(coupon(20_940)), List.of(new Charge("delivery", 1000)),
                189_460L, CNY);

        assertThat(i.total()).isEqualTo(Total.EXACT);
        assertThat(i.netUahMinor()).isEqualTo(1_168_452);                    // ¥1 884,60 × 6,20 = 11 684,52 ₴
        assertThat(i.lines().stream().mapToLong(LineMoney::netUahMinor).sum()).isEqualTo(1_168_452);
        assertThat(i.chargesMinor()).isEqualTo(1000);
    }

    @Test
    void noRateMeansNoUahSums() {
        Invoice i = InvoiceMoney.calculate(lines(100), List.of(), List.of(), 100L, null);

        assertThat(i.problems()).containsExactly(Problem.NO_RATE);
        assertThat(i.lines().getFirst().netUahMinor()).isNull();
    }

    /** Whatever the sums are, the lines add up exactly and none becomes negative. */
    @Test
    void randomDocumentsAddUp() {
        Random r = new Random(48);
        for (int n = 0; n < 20_000; n++) {
            List<Line> lines = new ArrayList<>();
            for (int k = 1 + r.nextInt(30); k > 0; k--) {
                lines.add(new Line(k, 1 + r.nextInt(50), r.nextInt(5_000_000)));
            }
            long goods = lines.stream().mapToLong(Line::grossMinor).sum();
            long coupon = goods == 0 ? 0 : (long) (r.nextDouble() * goods);
            BigDecimal rate = BigDecimal.valueOf(1 + r.nextInt(600_000), 4);
            Invoice i = InvoiceMoney.calculate(lines, List.of(coupon(coupon)), List.of(), goods - coupon, rate);

            assertThat(i.settled()).isTrue();
            assertThat(i.lines().stream().mapToLong(LineMoney::netMinor).sum()).isEqualTo(goods - coupon);
            assertThat(i.lines().stream().mapToLong(LineMoney::netUahMinor).sum()).isEqualTo(BatchCost.toUah(goods - coupon, rate));
            assertThat(i.lines()).allMatch(l -> l.netMinor() >= 0 && l.netUahMinor() >= 0);
        }
    }

    @Test
    void theRetailOfANewProductIsTwicePurchaseRoundedToTen() {
        assertThat(InvoiceMoney.suggestedPriceMinor(8910, 1, CNY)).isEqualTo(110_000);     // ¥89,10 → 1 104,84 → 1 100 ₴
        assertThat(InvoiceMoney.suggestedPriceMinor(26730, 3, CNY)).isEqualTo(110_000);
        assertThat(InvoiceMoney.suggestedPriceMinor(0, 1, CNY)).isEqualTo(1000);
    }

    @Test
    void unitsKeepTheirPriceWhicheverBoxTheyComeIn() {
        assertThat(ExactUnitCosts.groups(10_000, 3, 1, 3)).containsExactly(new Group(1, 1, 3334), new Group(2, 2, 3333));
        assertThat(ExactUnitCosts.groups(10_000, 3, 1, 1)).containsExactly(new Group(1, 1, 3334));
        assertThat(ExactUnitCosts.groups(10_000, 3, 2, 2)).containsExactly(new Group(2, 2, 3333));
        assertThat(ExactUnitCosts.groups(0, 2, 1, 2)).containsExactly(new Group(1, 2, 0));
        assertThatThrownBy(() -> ExactUnitCosts.groups(10_000, 3, 3, 2)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anyDivisionIntoBoxesCostsTheSame() {
        Random r = new Random(7);
        for (int n = 0; n < 20_000; n++) {
            int qty = 1 + r.nextInt(200);
            long total = r.nextInt(10_000_000);
            long sum = 0;
            int next = 1;
            while (next <= qty) {
                int box = 1 + r.nextInt(qty - next + 1);
                List<Group> groups = ExactUnitCosts.groups(total, qty, next, box);
                assertThat(groups.size()).isLessThanOrEqualTo(2);
                sum += groups.stream().mapToLong(Group::totalMinor).sum();
                next += groups.stream().mapToInt(Group::qty).sum();
            }
            assertThat(sum).isEqualTo(total);
        }
    }

    @Test
    void theSplitIsExactForSumsBeyondLong() {
        Map<Long, Long> parts = BatchCost.split(Long.MAX_VALUE / 2, Map.of(1L, Long.MAX_VALUE / 3, 2L, Long.MAX_VALUE / 3 - 1, 3L, 7L));

        assertThat(parts.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(Long.MAX_VALUE / 2);
    }

    @ParameterizedTest
    @CsvSource({"100000, 200000, REREAD", "150000, 200000, REREAD", "70000, 200000, OK", "35000, 200000, OK", "14000, 100000, ASK",
            "155000, 200000, ASK", "50000, 40000, ASK", "19000, 200000, ASK"})
    void aStrangePurchasePriceIsAsked(long unit, long retail, Verdict verdict) {
        assertThat(PriceGuard.check(unit, retail, history(48000, 50000, 52000), TODAY).verdict()).isEqualTo(verdict);
    }

    @Test
    void aMovedSeparatorIsNamed() {
        PriceGuard.Decision d = PriceGuard.check(500_000, 200_000L, history(48000, 50000, 52000), TODAY);

        assertThat(d.reasons()).contains(Reason.ABOVE_RETAIL, Reason.MAYBE_SEPARATOR);
    }

    @Test
    void twoPurchasesAreNotAHistoryAndAnOldOneDoesNotCount() {
        assertThat(PriceGuard.check(150000, null, history(48000, 50000), TODAY).verdict()).isEqualTo(Verdict.OK);
        List<Purchase> old = new ArrayList<>(history(48000, 50000));
        old.add(new Purchase(52000, TODAY.minusDays(400)));
        assertThat(PriceGuard.check(150000, null, old, TODAY).medianMinor()).isNull();
    }

    /** The same value V115 computes in SQL (SuppliesImportIT compares the numbers only with each other). */
    @Test
    void theOrderKeyIgnoresPunctuation() {
        assertThat(SupplyOrderKey.of(1L, " ab-12 ")).isEqualTo(SupplyOrderKey.of(1L, "AB 12")).hasSize(32);
        assertThat(SupplyOrderKey.of(2L, "AB12")).isNotEqualTo(SupplyOrderKey.of(1L, "AB12"));
        assertThat(SupplyOrderKey.of(null, "AB12")).isNull();
        assertThat(SupplyOrderKey.of(1L, "—")).isNull();
    }

    private static List<Line> lines(long... gross) {
        List<Line> out = new ArrayList<>();
        for (long g : gross) {
            out.add(new Line(out.size() + 1, 1, g));
        }
        return out;
    }

    private static Discount coupon(long amount) {
        return new Discount("coupon", Set.of(), amount, false);
    }

    private static List<Purchase> history(long... units) {
        List<Purchase> out = new ArrayList<>();
        for (long u : units) {
            out.add(new Purchase(u, TODAY.minusDays(30L * (out.size() + 1))));
        }
        return out;
    }
}
