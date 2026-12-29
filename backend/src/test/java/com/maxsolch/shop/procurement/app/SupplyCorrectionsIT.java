package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostAction;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostRow;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyEntry;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** «Исправить»: the cost of what is sold follows the correction, the order of the customer does not. */
class SupplyCorrectionsIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyCorrections corrections;
    @Autowired
    private SupplySplitting splitting;
    @Autowired
    private SupplyCosts costs;
    @Autowired
    private SupplyHistory history;
    @Autowired
    private Checkout checkout;
    @Autowired
    private OrderPayments payments;
    @Autowired
    private CacheManager caches;

    private static SupplyCorrection price(String line, long unit, String currency) {
        return new SupplyCorrection(SupplyCorrectionKind.PRICE, line, null, unit, currency, null, "ошиблись в накладной");
    }

    private static SupplyCorrection rate(String document, String rate) {
        return new SupplyCorrection(SupplyCorrectionKind.RATE, null, document, null, null, rate, "другой курс");
    }

    private SupplyCorrectionPreview apply(SupplyView v, SupplyCorrection c) {
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        corrections.apply(id(v), key(), version(v), c, p.token());
        return p;
    }

    private void receive(SupplyView v, Product p, int qty, boolean finished) {
        long box = open(v);
        count(v, box, id(p), qty, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, finished);
    }

    private Order sell(Product p, int qty, long user, String phone) {
        Order o = checkout.createOrder(checkout(user, phone, p, qty));
        payments.markPaid(o.getId(), o.getTotalMinor());
        caches.getCache("metricsFacts").clear();
        return o;
    }

    private String line(SupplyView v) {
        return jdbc.queryForObject("SELECT MIN(id) FROM supply_lines WHERE supply_id = ?", String.class, id(v));
    }

    private String document(SupplyView v) {
        return jdbc.queryForObject("SELECT MIN(id) FROM supply_documents WHERE supply_id = ?", String.class, id(v));
    }

    private List<String> receipts(SupplyView v) {
        return jdbc.queryForList("SELECT CONCAT_WS(' ', receipt_kind, qty_arrived, unit_price_fx, manual_extra_minor) FROM preorder_batch_items"
                + " WHERE batch_id = ? ORDER BY id", String.class, batch(v).get("id"));
    }

    private String sums(SupplyView v) {
        return jdbc.queryForObject("SELECT CONCAT_WS(' ', IFNULL(net_fx_minor, '-'), net_uah_minor) FROM supply_lines WHERE id = ?", String.class, line(v));
    }

    /** The order was paid in dollars: {@code net} cents by the rate of 40. */
    private void inDollars(SupplyView v, long net) {
        jdbc.update("UPDATE supply_documents SET currency = 'USD', fx_rate = 40, rate_source = 'NBU' WHERE supply_id = ?", id(v));
        jdbc.update("UPDATE supply_lines SET net_fx_minor = ?, net_uah_minor = ? WHERE supply_id = ?", net, net * 40, id(v));
    }

    @Test
    void anotherPurchasePriceChangesTheProfitOfWhatIsSoldAndNotTheOrder() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 5, "700.00"));
        receive(v, mouse, 5, false);
        Order sold = sell(mouse, 3, 9_841_001L, "+380674481001");
        SupplyCostCommand close = new SupplyCostCommand(SupplyCostAction.CLOSE, null, null, false, false, null);
        costs.apply(id(v), key(), version(v), close, costs.preview(id(v), close).token());

        SupplyCorrection dearer = price(line(v), 80_000, "UAH");
        long before = version(v);
        SupplyCorrectionPreview p = corrections.preview(id(v), dearer);
        assertThat(List.of(p.was(), p.became())).containsExactly("70000", "80000");
        assertThat(p.rows()).singleElement().satisfies(r -> assertThat(List.of(r.cameBefore(), r.cameAfter(), r.purchaseBefore(), r.purchaseAfter(), r.unitBefore(),
                r.unitAfter())).containsExactly(5, 5, 350_000L, 400_000L, 70_000L, 80_000L));
        assertThat(p.sold()).isEqualTo(3);
        assertThat(p.profitAfterMinor() - p.profitBeforeMinor()).isEqualTo(-30_000);
        assertThat(p.sales()).containsExactly(new SupplyCorrectedSale(UuidUtil.toString(sold.getId()), 3, 3, p.profitBeforeMinor(), p.profitAfterMinor()));
        assertThat(version(v)).isEqualTo(before);
        assertThat(receipts(v)).containsExactly("NORMAL 5 70000 0");
        assertThat(batch(v)).containsEntry("costs_final", true);

        refused(SupplyError.PREVIEW_CHANGED, () -> corrections.apply(id(v), key(), version(v), price(line(v), 90_000, "UAH"), p.token()));
        refused(SupplyError.REASON_REQUIRED, () -> corrections.apply(id(v), key(), version(v),
                new SupplyCorrection(SupplyCorrectionKind.PRICE, line(v), null, 80_000L, "UAH", null, " "), p.token()));
        assertThat(receipts(v)).containsExactly("NORMAL 5 70000 0");
        UUID once = key();
        SupplyMutation done = corrections.apply(id(v), once, before, dearer, p.token());
        assertThat(corrections.apply(id(v), once, before, dearer, p.token())).isEqualTo(done);
        assertThat(version(v)).isEqualTo(before + 1);
        assertThat(receipts(v)).containsExactly("NORMAL 5 80000 0");
        assertThat(sums(v)).isEqualTo("400000 400000");
        assertThat(batch(v)).containsEntry("costs_final", false);
        assertThat(longOf("total_minor", sold.getId())).isEqualTo(sold.getTotalMinor());
        assertThat(priceOf(mouse)).isEqualTo(190_000);
        assertThat(stockOf(mouse)).isEqualTo(2);
        assertThat(corrections.preview(id(v), dearer).token()).isNull();

        SupplyEntry told = history.page(id(v), null).items().getFirst();
        assertThat(told.reason()).isEqualTo("ошиблись в накладной");
        assertThat(told.reversible()).isFalse();
        assertThat(told.correction().sales()).isEqualTo(p.sales());
        as(OTHER);
        SupplyEntry hidden = history.page(id(v), null).items().getFirst();
        assertThat(Arrays.asList(hidden.correction(), hidden.reason())).containsOnlyNulls();
        refused(SupplyError.FINANCE_ONLY, () -> corrections.preview(id(v), dearer));
    }

    @Test
    void whatWasPaidOnTopForAReplacementStaysOnTop() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        receive(v, mouse, 2, true);
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'REPLACEMENT', unit_price_fx = 70500 WHERE batch_id = ?", batch(v).get("id"));
        jdbc.update("UPDATE supply_lines SET qty_received = 0, qty_replaced = 2 WHERE supply_id = ?", id(v));
        apply(v, price(line(v), 60_000, "UAH"));
        assertThat(receipts(v)).containsExactly("REPLACEMENT 2 60500 0");
    }

    /** 10,00 $ for three units: 400,00 ₴ by the rate of 40 and 413,30 ₴ by 41,33. */
    @Test
    void anotherRateCountsTheOrderAndItsChargesAgain() {
        Product mouse = shown(40_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "133.00"));
        inDollars(v, 1_000);
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency, fx_rate, supply_source_key, allocation_data) VALUES (?, 'DOMESTIC', 300, 'USD', 40,"
                + " UNHEX(SHA2(?, 256)), JSON_OBJECT('schemaVersion', 1, 'method', 'BY_VALUE', 'lines', JSON_ARRAY(), 'weights', JSON_OBJECT(), 'document', ?))",
                batch(v).get("id"), "charge" + id(v), Long.valueOf(document(v)));
        // nothing has come: the sum of the line stays exact
        apply(v, rate(document(v), "41,33"));
        assertThat(sums(v)).isEqualTo("1000 41330");
        assertThat(jdbc.queryForObject("SELECT fx_rate FROM batch_expenses WHERE batch_id = ?", java.math.BigDecimal.class, batch(v).get("id"))).isEqualByComparingTo("41.33");
        apply(v, rate(document(v), "40"));

        receive(v, mouse, 2, true);
        assertThat(receipts(v)).containsExactly("NORMAL 1 13334 4000", "NORMAL 1 13333 4000");
        SupplyCorrectionPreview p = apply(v, rate(document(v), "41.33"));
        assertThat(List.of(p.was(), p.became())).containsExactly("40", "41.33");
        // 124,00 ₴ of the charge on three units
        assertThat(receipts(v)).containsExactly("NORMAL 1 13777 4133", "NORMAL 1 13777 4133");
        assertThat(sums(v)).isEqualTo("1000 41331");
        receive(v, mouse, 1, false);
        assertThat(receipts(v)).containsExactly("NORMAL 1 13777 4133", "NORMAL 1 13777 4133", "NORMAL 1 13777 4133");
        assertThat(jdbc.queryForMap("SELECT rate_source, rate_on FROM supply_documents WHERE supply_id = ?", id(v))).containsEntry("rate_source", "MANUAL")
                .containsEntry("rate_on", null);
        assertThat(corrections.preview(id(v), rate(document(v), "41.3300")).token()).isNull();

        // a price typed in hryvnias is not of the paper: another rate leaves it alone
        apply(v, price(line(v), 15_000, "UAH"));
        assertThat(sums(v)).isEqualTo("- 45000");
        apply(v, rate(document(v), "50"));
        assertThat(sums(v)).isEqualTo("- 45000");
        assertThat(costs.view(id(v)).rows()).extracting(SupplyCostRow::unitAfterMinor).containsExactly(20_000L);
        refused(SupplyError.NOT_FOUND, () -> corrections.preview(id(v), rate("1", "50")));
        refused(SupplyError.VALIDATION, () -> corrections.preview(id(v), rate(document(v), null)));
    }

    /** A supply received on the old screen is kept in the currency it was bought in. */
    @Test
    void whatWasReceivedInYuanIsCorrectedInYuan() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 4, "600.00"));
        receive(v, mouse, 4, false);
        Object batch = batch(v).get("id");
        jdbc.update("UPDATE supplies SET details = JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON)) WHERE id = ?", id(v));
        jdbc.update("UPDATE preorder_batches SET currency = 'CNY', fx_rate = 6 WHERE id = ?", batch);
        jdbc.update("UPDATE supply_documents SET currency = 'CNY', fx_rate = 6, state = 'LEGACY' WHERE supply_id = ?", id(v));
        jdbc.update("UPDATE preorder_batch_items SET unit_price_fx = 10000, receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch);
        jdbc.update("UPDATE supply_lines SET net_fx_minor = 40000 WHERE supply_id = ?", id(v));
        sell(mouse, 1, 9_841_002L, "+380674481002");

        refused(SupplyError.VALIDATION, () -> corrections.preview(id(v), price(line(v), 66_000, "UAH")));
        SupplyCorrectionPreview p = apply(v, price(line(v), 11_000, "CNY"));
        assertThat(List.of(p.was(), p.became())).containsExactly("10000", "11000");
        assertThat(p.profitAfterMinor() - p.profitBeforeMinor()).isEqualTo(-6_000);
        assertThat(receipts(v)).containsExactly("LEGACY 4 11000 0");
        assertThat(sums(v)).isEqualTo("44000 264000");

        p = apply(v, rate(document(v), "6.5"));
        assertThat(p.profitAfterMinor() - p.profitBeforeMinor()).isEqualTo(-5_500);
        assertThat(receipts(v)).containsExactly("LEGACY 4 11000 0");
        assertThat(sums(v)).isEqualTo("44000 286000");
        assertThat((java.math.BigDecimal) batch(v).get("fx_rate")).isEqualByComparingTo("6.5");
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(286_000);
    }

    @Test
    void aDividedLineDoesNotBringTheOldPriceBack() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 4, "600.00"));
        splitting.split(id(v), key(), version(v), Long.parseLong(line(v)), List.of(1, 3));
        String part = jdbc.queryForObject("SELECT MAX(id) FROM supply_lines WHERE supply_id = ?", String.class, id(v));
        apply(v, price(part, 65_000, "UAH"));
        refused(SupplyError.HAS_DEPENDENCIES, () -> splitting.join(id(v), key(), version(v), Long.parseLong(part)));
        assertThat(jdbc.queryForObject("SELECT CAST(details->>'$.tally.netUah' AS SIGNED) FROM supplies WHERE id = ?", Long.class, id(v))).isEqualTo(255_000);
        apply(v, price(part, 60_000, "UAH"));
        splitting.join(id(v), key(), version(v), Long.parseLong(part));
    }
}
