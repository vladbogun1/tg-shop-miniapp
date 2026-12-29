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
    private SupplyTakingBack takingBack;
    @Autowired
    private SupplyHistory history;
    @Autowired
    private Checkout checkout;
    @Autowired
    private OrderPayments payments;
    @Autowired
    private CacheManager caches;

    private static SupplyCorrection price(String line, long unit, String currency) {
        return new SupplyCorrection(SupplyCorrectionKind.PRICE, line, null, unit, currency, null, null, "ошиблись в накладной");
    }

    private static SupplyCorrection rate(String document, String rate) {
        return new SupplyCorrection(SupplyCorrectionKind.RATE, null, document, null, null, rate, null, "другой курс");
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
                new SupplyCorrection(SupplyCorrectionKind.PRICE, line(v), null, 80_000L, "UAH", null, null, " "), p.token()));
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

    private static SupplyCorrection qty(String line, int units) {
        return new SupplyCorrection(SupplyCorrectionKind.QTY, line, null, null, null, null, units, "пересчитали");
    }

    private String phase(SupplyView v) {
        return jdbc.queryForObject("SELECT phase FROM supplies WHERE id = ?", String.class, id(v));
    }

    /** The shelf, its lots and the sales of the goods tell the same. */
    private void agrees(Product p, int stock) {
        assertThat(stockOf(p)).isEqualTo(stock);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(qty_left), 0) FROM stock_lots WHERE product_id = ?", Integer.class, (Object) p.getId())).isEqualTo(stock);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(i.quantity - COALESCE(a.qty, 0)), 0) FROM order_items i LEFT JOIN (SELECT order_item_id, SUM(qty) qty"
                + " FROM order_item_lots GROUP BY order_item_id) a ON a.order_item_id = i.id WHERE i.product_id = ?", Integer.class, (Object) p.getId())).isZero();
    }

    @Test
    void unitsThatNeverCameGoOffTheShelfAndAreExpectedAgain() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 5, "700.00"));
        receive(v, mouse, 5, false);
        sell(mouse, 2, 9_841_003L, "+380674481003");

        refused(SupplyError.NEGATIVE_STOCK, () -> corrections.preview(id(v), qty(line(v), 1)));
        refused(SupplyError.BAD_QUANTITY, () -> corrections.preview(id(v), qty(line(v), -1)));
        as(OTHER);
        SupplyCorrectionPreview p = apply(v, qty(line(v), 3));
        assertThat(List.of(p.was(), p.became())).containsExactly("5", "3");
        assertThat(p.rows()).singleElement().satisfies(r -> {
            assertThat(List.of(r.cameBefore(), r.cameAfter())).containsExactly(5, 3);
            assertThat(Arrays.asList(r.purchaseBefore(), r.purchaseAfter(), r.unitBefore(), r.unitAfter())).containsOnlyNulls();
        });
        assertThat(Arrays.asList(p.profitBeforeMinor(), p.profitAfterMinor())).containsOnlyNulls();
        assertThat(p.warnings()).containsExactly("EXPECTED_AGAIN");
        SupplyEntry told = history.page(id(v), null).items().getFirst();
        assertThat(told.reason()).isEqualTo("пересчитали");
        assertThat(told.correction().became()).isEqualTo("3");
        // more than was ordered is a purchase
        refused(SupplyError.FINANCE_ONLY, () -> corrections.preview(id(v), qty(line(v), 6)));
        as(FINANCE);
        assertThat(receipts(v)).containsExactly("NORMAL 3 70000 0");
        assertThat(phase(v)).isEqualTo("PARTIAL");
        agrees(mouse, 1);

        // the rest comes with the next box: the numbers it had are free again
        receive(v, mouse, 2, false);
        assertThat(phase(v)).isEqualTo("RECEIVED");
        assertThat(receipts(v)).containsExactly("NORMAL 3 70000 0", "NORMAL 2 70000 0");
        agrees(mouse, 3);
    }

    @Test
    void whatIsSoldOrPromisedIsNotTakenOff() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        receive(v, mouse, 3, false);
        sell(mouse, 2, 9_841_004L, "+380674481004");
        jdbc.update("UPDATE products SET stock = stock + 4 WHERE id = ?", (Object) mouse.getId());
        refused(SupplyError.SALE_PROOF_REQUIRED, () -> corrections.preview(id(v), qty(line(v), 1)));
        jdbc.update("UPDATE products SET stock = stock - 4 WHERE id = ?", (Object) mouse.getId());

        Product pad = shown(80_000);
        waiting(pad);
        waiting(pad);
        SupplyView w = expected(new Bought(id(pad), 2, "300.00"));
        receive(w, pad, 2, false);
        refused(SupplyError.HOLD_CONFLICT, () -> corrections.preview(id(w), qty(line(w), 1)));
    }

    @Test
    void whatCameBesidesTheOrderCostsTheSameAndServesTheQueue() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        long all = jdbc.update("UPDATE supply_lines SET net_uah_minor = 210001, net_fx_minor = 210001 WHERE supply_id = ?", id(v));
        assertThat(all).isEqualTo(1);
        refused(SupplyError.NOT_RECEIVED, () -> corrections.preview(id(v), qty(line(v), 2)));
        receive(v, mouse, 2, true);
        long user = waiting(mouse);
        jdbc.update("UPDATE preorder_subscriptions SET qty = 4 WHERE user_id = ?", user);

        SupplyCorrectionPreview p = apply(v, qty(line(v), 5));
        assertThat(p.warnings()).containsExactly("LINE_GROWS", "QUEUE_GETS");
        assertThat(placeOf(user)).isEqualTo("HELD:4");
        assertThat(sums(v)).isEqualTo("350001 350001");
        assertThat(receipts(v)).containsExactly("NORMAL 1 70001 0", "NORMAL 1 70000 0", "NORMAL 3 70000 0");
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(350_001);
        assertThat(priceOf(mouse)).isEqualTo(190_000);
        assertThat(phase(v)).isEqualTo("RECEIVED");
        agrees(mouse, 5);
    }

    /** Received on the old screen in yuan: the next box is in hryvnias, and what is on the shelf costs as before. */
    @Test
    void theRestOfAnOldSupplyComesInHryvnias() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 4, "600.00"));
        receive(v, mouse, 4, false);
        Object batch = batch(v).get("id");
        jdbc.update("UPDATE supplies SET details = JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON)) WHERE id = ?", id(v));
        jdbc.update("UPDATE preorder_batches SET currency = 'CNY', fx_rate = 6 WHERE id = ?", batch);
        jdbc.update("UPDATE preorder_batch_items SET unit_price_fx = 10000, receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch);

        apply(v, qty(line(v), 3));
        assertThat(receipts(v)).containsExactly("LEGACY 3 60000 0");
        assertThat(batch(v)).containsEntry("currency", "UAH");
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(240_000);
        receive(v, mouse, 1, false);
        assertThat(receipts(v)).containsExactly("LEGACY 3 60000 0", "NORMAL 1 60000 0");
        agrees(mouse, 4);
    }

    @Test
    void aBoxWithACorrectedNumberIsStillTakenBackWhole() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 5, "700.00"));
        receive(v, mouse, 5, false);
        apply(v, qty(line(v), 4));
        apply(v, qty(line(v), 6));
        long box = Long.parseLong(queries.one(id(v)).boxes().getLast().id());
        takingBack.box(id(v), box, key(), version(v), "не та коробка");
        assertThat(receipts(v)).isEmpty();
        agrees(mouse, 0);
        apply(v, price(line(v), 60_000, "UAH"));
        refused(SupplyError.NOT_RECEIVED, () -> corrections.preview(id(v), qty(line(v), 1)));
    }
}
