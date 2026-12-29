package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.finance.app.SupplySales;
import com.maxsolch.shop.media.app.ImageStorageService.StoredObject;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostAction;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostRow;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostTerms;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostView;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyEntry;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.BatchExpense.Kind;
import com.maxsolch.shop.procurement.domain.NbuRates;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCostGap;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The delivery and the other expenses: what they do to the cost of every unit, also of those already sold. */
class SupplyCostsIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyCosts costs;
    @Autowired
    private SupplyExpenseFiles files;
    @Autowired
    private SupplyDayRates rates;
    @Autowired
    private SupplySales sales;
    @MockitoBean
    private NbuRates bank;
    @Autowired
    private SupplyHistory history;
    @Autowired
    private SupplyTasks tasks;
    @Autowired
    private Checkout checkout;
    @Autowired
    private OrderPayments payments;
    @Autowired
    private CacheManager caches;

    private static SupplyCostTerms terms(Kind kind, long amount, Allocation method, Map<String, Long> parts) {
        return new SupplyCostTerms(kind, amount, "UAH", null, null, null, method, null, parts, null);
    }

    private static SupplyCostCommand add(SupplyCostTerms t) {
        return new SupplyCostCommand(SupplyCostAction.ADD, null, t, false, false, null);
    }

    private static SupplyCostCommand of(SupplyCostAction action, String expense, String reason) {
        return new SupplyCostCommand(action, expense, null, false, false, reason);
    }

    private SupplyCostPreview apply(SupplyView v, SupplyCostCommand c) {
        SupplyCostPreview p = costs.preview(id(v), c);
        costs.apply(id(v), key(), version(v), c, p.token());
        return p;
    }

    private void receive(SupplyView v, Map<Product, Integer> goods) {
        long box = open(v);
        goods.forEach((p, qty) -> {
            count(v, box, id(p), qty, null, 0);
            agree(v, box, id(p), Way.KEEP, null);
        });
        post(v, box, false);
    }

    private Order sell(Product p, long user, String phone) {
        Order o = checkout.createOrder(checkout(user, phone, p, 1));
        payments.markPaid(o.getId(), o.getTotalMinor());
        caches.getCache("metricsFacts").clear();
        return o;
    }

    private static List<Long> units(List<SupplyCostRow> rows) {
        return rows.stream().map(SupplyCostRow::unitAfterMinor).toList();
    }

    private SupplyTask.Kind task(SupplyView v) {
        return tasks.open(Instant.now()).stream().filter(t -> t.id() == id(v)).map(t -> t.task().kind()).findFirst().orElse(null);
    }

    /** The example of the concept: 16 units for 11 684,52 ₴, one of them sold for 2 490 ₴, and 960 ₴ of the delivery after that. */
    @Test
    void aLateBillChangesTheProfitOfWhatIsSoldAndNotTheReceiptOfTheCustomer() {
        Product mouse = shown(249_000);
        Product pad = shown(149_000);
        SupplyView v = expected(new Bought(id(mouse), 1, "1110.42"), new Bought(id(pad), 15, "704.94"));
        receive(v, Map.of(mouse, 1, pad, 15));
        Order sold = sell(mouse, 9_840_001L, "+380674480001");
        apply(v, of(SupplyCostAction.CLOSE, null, null));
        assertThat(batch(v)).containsEntry("costs_final", true);

        SupplyCostCommand bill = new SupplyCostCommand(SupplyCostAction.ADD, null, terms(Kind.FREIGHT, 96_000, Allocation.BY_QTY, null), false, false, null);
        SupplyCostPreview p = costs.preview(id(v), bill);
        assertThat(List.of(p.totalBeforeMinor(), p.totalAfterMinor(), p.leftMinor())).containsExactly(1_168_452L, 1_264_452L, 0L);
        assertThat(units(p.rows())).containsExactly(117_042L, 76_494L);
        assertThat(p.rows()).extracting(SupplyCostRow::shareMinor).containsExactly(6_000L, 90_000L);
        assertThat(p.impact()).isEqualTo(new SupplyCostViews.SupplyCostImpact(16, 1, 0, 137_958L, 131_958L));
        refused(SupplyError.REASON_REQUIRED, () -> costs.apply(id(v), key(), version(v), bill, p.token()));

        apply(v, new SupplyCostCommand(SupplyCostAction.ADD, null, bill.terms(), false, false, "счёт пришёл позже"));

        SupplyCostView now = costs.view(id(v));
        assertThat(now.closed()).isFalse();
        assertThat(now.freight()).isEqualTo(Supply.Freight.INVOICED);
        assertThat(now.gaps()).isEmpty();
        assertThat(List.of(now.purchaseMinor(), now.expensesMinor(), now.leftMinor(), now.roundingMinor())).containsExactly(1_168_452L, 96_000L, 0L, 0L);
        assertThat(batch(v)).containsEntry("costs_final", false);
        assertThat(costs.preview(id(v), of(SupplyCostAction.CLOSE, null, null)).impact().profitBeforeMinor()).isEqualTo(131_958);
        assertThat(longOf("total_minor", sold.getId())).isEqualTo(249_000);
        assertThat(sales.of(id(v))).satisfies(x -> {
            assertThat(List.of(x.arrived(), x.sold(), x.reserved(), x.left())).containsExactly(16, 1, 0, 15);
            assertThat(List.of(x.revenueMinor(), x.costMinor(), x.profitMinor(), x.leftMinor())).containsExactly(249_000L, 117_042L, 131_958L, 1_147_410L);
            assertThat(x.lines()).hasSameSizeAs(now.rows());
            assertThat(x.lines()).filteredOn(l -> l.sold() > 0).singleElement().satisfies(l -> {
                assertThat(l.lineId()).isEqualTo(now.rows().getFirst().lineId());
                assertThat(l.left()).isEqualTo(l.arrived() - 1);
                assertThat(l.unitMinor()).isEqualTo(117_042L);
                assertThat(l.average()).isFalse();
            });
            assertThat(x.sales()).singleElement().satisfies(one -> {
                assertThat(one.orderId()).isEqualTo(UuidUtil.toString(sold.getId()));
                assertThat(one.lineId()).isEqualTo(now.rows().getFirst().lineId());
                assertThat(List.of(one.revenueMinor(), one.unitMinor(), one.profitMinor())).containsExactly(249_000L, 117_042L, 131_958L);
            });
        });
        apply(v, of(SupplyCostAction.CLOSE, null, null));
        assertThat(costs.view(id(v))).satisfies(x -> {
            assertThat(x.closed()).isTrue();
            assertThat(x.revision()).isEqualTo(now.revision() + 1);
        });

        SupplyEntry told = history.page(id(v), null).items().get(1);
        assertThat(told.reason()).isEqualTo("счёт пришёл позже");
        assertThat(told.reversible()).isFalse();
        assertThat(List.of(told.costs().amountMinor(), told.costs().profitBefore(), told.costs().profitAfter())).containsExactly(96_000L, 137_958L, 131_958L);
        as(OTHER);
        SupplyEntry hidden = history.page(id(v), null).items().get(1);
        assertThat(Arrays.asList(hidden.costs(), hidden.reason())).containsOnlyNulls();
        refused(SupplyError.FINANCE_ONLY, () -> costs.view(id(v)));
    }

    @Test
    void theSharesTypedByHandMakeUpTheExpenseAndKopecksAreNotLost() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"), new Bought(id(pad), 2, "300.00"));
        receive(v, Map.of(mouse, 3, pad, 2));
        List<String> lines = costs.view(id(v)).rows().stream().map(SupplyCostRow::lineId).toList();

        refused(SupplyError.UNALLOCATED, () -> costs.preview(id(v), add(terms(Kind.CUSTOMS, 10_000, Allocation.MANUAL, Map.of(lines.get(0), 9_999L)))));
        apply(v, add(terms(Kind.CUSTOMS, 10_000, Allocation.MANUAL, Map.of(lines.get(0), 10_000L))));
        SupplyCostView one = costs.view(id(v));
        assertThat(one.rows()).extracting(SupplyCostRow::extraAfterMinor).containsExactly(10_000L, 0L);
        assertThat(one.roundingMinor()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT SUM(manual_extra_minor) FROM preorder_batch_items WHERE batch_id = ?", Long.class, batch(v).get("id"))).isEqualTo(10_000);

        // grams of a unit stay with the goods: 300 g of 500 g in all
        SupplyCostPreview weighed = apply(v, add(terms(Kind.DOMESTIC, 5_000, Allocation.BY_WEIGHT, Map.of(lines.get(0), 100L, lines.get(1), 100L))));
        assertThat(weighed.method()).isEqualTo(Allocation.BY_WEIGHT);
        assertThat(weighed.rows()).extracting(SupplyCostRow::shareMinor).containsExactly(3_000L, 2_000L);
        assertThat(costs.preview(id(v), add(terms(Kind.BROKER, 700, null, null))).method()).isEqualTo(Allocation.BY_WEIGHT);
        assertThat(costs.preview(id(v), add(terms(Kind.BANK, 700, null, null))).method()).isEqualTo(Allocation.BY_VALUE);

        String customs = one.expenses().getFirst().id();
        SupplyCostTerms back = new SupplyCostTerms(Kind.CUSTOMS, -4_000L, "UAH", null, null, null, Allocation.BY_QTY, List.of(lines.get(0)), null, customs);
        apply(v, add(back));
        assertThat(costs.view(id(v)).rows().getFirst().extraAfterMinor()).isEqualTo(10_000 + 3_000 - 4_000);
        refused(SupplyError.HAS_DEPENDENCIES, () -> costs.preview(id(v), of(SupplyCostAction.REMOVE, customs, null)));
        apply(v, of(SupplyCostAction.REMOVE, costs.view(id(v)).expenses().getLast().id(), null));
        apply(v, of(SupplyCostAction.REMOVE, customs, null));
        assertThat(costs.view(id(v)).rows()).extracting(SupplyCostRow::extraAfterMinor).containsExactly(3_000L, 2_000L);
    }

    @Test
    void nothingIsWrittenTwiceOrByAnOldCalculation() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "700.00"));
        receive(v, Map.of(mouse, 2));
        SupplyCostCommand fee = add(terms(Kind.BANK, 5_000, null, null));
        SupplyCostPreview old = costs.preview(id(v), add(terms(Kind.OTHER, 100, null, null)));
        apply(v, fee);

        SupplyCostPreview again = costs.preview(id(v), fee);
        assertThat(again.duplicate()).isTrue();
        assertThat(again.token()).isNull();
        refused(SupplyError.DUPLICATE_EXPENSE, () -> costs.apply(id(v), key(), version(v), fee, null));
        refused(SupplyError.PREVIEW_CHANGED, () -> costs.apply(id(v), key(), version(v), add(terms(Kind.OTHER, 100, null, null)), old.token()));
        apply(v, new SupplyCostCommand(SupplyCostAction.ADD, null, fee.terms(), true, false, null));
        assertThat(costs.view(id(v)).expensesMinor()).isEqualTo(10_000);

        SupplyCostTerms much = new SupplyCostTerms(Kind.OTHER, -200_000L, "UAH", null, null, "вернули", null, null, null, null);
        assertThat(costs.preview(id(v), add(much)).belowZero()).isTrue();
        refused(SupplyError.COST_BELOW_ZERO, () -> costs.apply(id(v), key(), version(v), add(much), null));
        assertThat(units(apply(v, new SupplyCostCommand(SupplyCostAction.ADD, null, much, false, true, null)).rows())).containsExactly(-25_000L);
    }

    @Test
    void theCostsAreClosedOnlyWhenEverythingIsKnown() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        assertThat(costs.view(id(v)).gaps()).containsExactly(SupplyCostGap.GOODS_COMING);
        apply(v, add(new SupplyCostTerms(Kind.BROKER, 1_000L, "USD", null, null, null, null, null, null, null)));
        long box = open(v);
        assertThat(costs.view(id(v)).gaps()).containsExactly(SupplyCostGap.GOODS_COMING, SupplyCostGap.BOX_OPEN, SupplyCostGap.NO_RATE);
        count(v, box, id(mouse), 3, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, false);

        SupplyView seen = set(queries.one(id(v)), SupplyEdit.FREIGHT, "supply", "INVOICED", "FREE");
        assertThat(task(v)).isEqualTo(SupplyTask.Kind.FREIGHT_BILL);
        assertThat(costs.view(id(seen)).gaps()).containsExactly(SupplyCostGap.BILL_MISSING, SupplyCostGap.NO_RATE);
        SupplyCostCommand close = of(SupplyCostAction.CLOSE, null, null);
        assertThat(costs.preview(id(v), close).token()).isNull();
        org.assertj.core.api.Assertions.assertThatExceptionOfType(DomainException.class).isThrownBy(() -> costs.apply(id(v), key(), version(v), close, null))
                .satisfies(e -> assertThat(e.errorCode()).isEqualTo(SupplyError.COSTS_NOT_READY));

        String broker = costs.view(id(v)).expenses().getFirst().id();
        apply(v, new SupplyCostCommand(SupplyCostAction.CHANGE, broker, new SupplyCostTerms(Kind.BROKER, 1_000L, "USD", "41,5", null, null, null, null, null, null),
                false, false, null));
        apply(v, add(terms(Kind.FREIGHT, 9_000, null, null)));
        assertThat(task(v)).isNull();
        apply(v, close);
        assertThat(costs.view(id(v)).rows().getFirst().unitAfterMinor()).isEqualTo(70_000 + (41_500 + 9_000 + 1) / 3);
        refused(SupplyError.FIELD_LOCKED, () -> set(queries.one(id(v)), SupplyEdit.FREIGHT, "supply", "FREE", "INVOICED"));
        refused(SupplyError.REASON_REQUIRED, () -> apply(v, of(SupplyCostAction.OPEN, null, " ")));
        apply(v, of(SupplyCostAction.OPEN, null, "ждём ещё счёт"));
        assertThat(costs.view(id(v)).closed()).isFalse();
    }

    private static UploadedFile bill(String name) {
        return UploadedFile.of(new MockMultipartFile("file", name, "application/pdf", "%PDF-1.4 bill".getBytes()));
    }

    /** The storage is not a part of the transaction: no row names a missing file and no file is left without a row. */
    @Test
    void theBillIsKeptWithItsExpenseOnceAndGoesWithIt() throws IOException {
        SupplyView v = expected(new Bought(id(shown(190_000)), 2, "950"));
        apply(v, add(terms(Kind.CUSTOMS, 5_000, null, null)));
        long expense = Long.parseLong(costs.view(id(v)).expenses().getFirst().id());
        when(imageStorageService.uploadCostingDocument(any(), anyLong())).thenReturn("costing/1", "costing/2", "costing/3");

        UUID key = key();
        long seen = version(v);
        SupplyMutation done = files.add(id(v), expense, key, seen, bill("счёт.pdf"));
        assertThat(files.add(id(v), expense, key, seen, bill("счёт.pdf"))).isEqualTo(done);
        refused(SupplyError.IDEMPOTENCY_REUSED, () -> files.add(id(v), expense, key, seen, bill("другой.pdf")));
        verify(imageStorageService, times(1)).uploadCostingDocument(any(), anyLong());
        SupplyCostViews.SupplyCostFile kept = costs.view(id(v)).expenses().getFirst().files().getFirst();
        assertThat(kept.name()).isEqualTo("счёт.pdf");

        refused(SupplyError.VERSION_CONFLICT, () -> files.add(id(v), expense, key(), seen, bill("ещё.pdf")));
        verify(imageStorageService).deleteQuietly("costing/2");
        verify(imageStorageService, never()).deleteQuietly("costing/1");

        long file = Long.parseLong(kept.id());
        when(imageStorageService.get("costing/1")).thenReturn(new StoredObject(new ByteArrayInputStream("bill".getBytes()), "application/pdf"), (StoredObject) null);
        assertThat(files.read(id(v), expense, file).stream().readAllBytes()).isEqualTo("bill".getBytes());
        refused(SupplyError.FILE_GONE, () -> files.read(id(v), expense, file));
        SupplyView another = expected(new Bought(id(shown(190_000)), 1, "950"));
        refused(SupplyError.EXPENSE_GONE, () -> files.read(id(another), expense, file));

        jdbc.update("update supplies set freight_closed = 1 where id = ?", id(v));
        refused(SupplyError.FILE_LOCKED, () -> files.remove(id(v), expense, file, key(), version(v)));
        jdbc.update("update supplies set freight_closed = 0 where id = ?", id(v));

        files.add(id(v), expense, key(), version(v), bill("второй.pdf"));
        files.remove(id(v), expense, file, key(), version(v));
        verify(imageStorageService).deleteQuietly("costing/1");
        verify(imageStorageService, never()).deleteQuietly("costing/3");
        apply(v, of(SupplyCostAction.REMOVE, String.valueOf(expense), null));
        verify(imageStorageService).deleteQuietly("costing/3");
        as(OTHER);
        refused(SupplyError.FINANCE_ONLY, () -> files.read(id(v), expense, file));
    }

    @Test
    void theRateOfADayIsAHintForWhoeverFillsTheSupplyIn() {
        SupplyView v = expected(new Bought(id(shown(190_000)), 1, "950"));
        LocalDate day = LocalDate.of(2026, 12, 1);
        when(bank.rate("CNY", day)).thenReturn(new BigDecimal("6.1500"));
        assertThat(rates.of(id(v), "CNY", day)).isEqualTo(new SupplyDayRates.SupplyDayRate("CNY", "6.15", day));
        refused(SupplyError.VALIDATION, () -> rates.of(id(v), "XXX", day));
        refused(SupplyError.VALIDATION, () -> rates.of(id(v), "CNY", LocalDate.of(2100, 1, 1)));
        as(OTHER);
        refused(SupplyError.NOT_OWNER, () -> rates.of(id(v), "CNY", day));
    }
}
