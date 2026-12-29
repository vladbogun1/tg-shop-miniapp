package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderLifecycle;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectedRow;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplySoldGoods;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** «Исправить»: the cost of what is sold follows the correction, the order of the customer does not. */
class SupplyCorrectionsIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyCorrections corrections;
    @Autowired
    private SupplySplitting splitting;
    @Autowired
    private SupplyCosts costs;
    @Autowired
    private SupplyCancelling cancelling;
    @Autowired
    private SupplyTakingBack takingBack;
    @Autowired
    private SupplyHistory history;
    @Autowired
    private Checkout checkout;
    @Autowired
    private OrderPayments payments;
    @Autowired
    private OrderLifecycle lifecycle;
    @Autowired
    private CacheManager caches;

    private static SupplyCorrection price(String line, long unit, String currency) {
        return new SupplyCorrection(SupplyCorrectionKind.PRICE, line, null, unit, currency, null, null, null, null, null, "ошиблись в накладной", null);
    }

    private static SupplyCorrection rate(String document, String rate) {
        return new SupplyCorrection(SupplyCorrectionKind.RATE, null, document, null, null, rate, null, null, null, null, "другой курс", null);
    }

    private SupplyCorrectionPreview apply(SupplyView v, SupplyCorrection c) {
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        corrections.apply(id(v), key(), version(v), p.price() == null ? c : priced(c, p, Way.KEEP, null), p.token());
        return p;
    }

    private static SupplyCorrection priced(SupplyCorrection c, SupplyCorrectionPreview p, Way way, Long price) {
        return new SupplyCorrection(c.kind(), c.lineId(), c.documentId(), c.unitMinor(), c.currency(), c.rate(), c.units(), c.goods(), c.instead(), c.sales(), c.reason(),
                new SupplyPriceChoice(p.rows().getFirst().goods(), way, price, p.price().seen()));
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
                new SupplyCorrection(SupplyCorrectionKind.PRICE, line(v), null, 80_000L, "UAH", null, null, null, null, null, " ", null), p.token()));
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

    @Test
    void aChargeSpreadByHandIsStillOfTheOrder() {
        Product mouse = shown(40_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "200.00"));
        inDollars(v, 1_000);
        jdbc.update("UPDATE supply_documents SET evidence = JSON_OBJECT('schemaVersion', 1, 'amounts', JSON_ARRAY(JSON_OBJECT('key', 'fee1', 'kind', 'FEE', 'amountMinor', 300)))"
                + " WHERE id = ?", Long.valueOf(document(v)));
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency, fx_rate, supply_source_key, allocation_data) VALUES (?, 'DOMESTIC', 300, 'USD', 40,"
                + " UNHEX(SHA2(?, 256)), JSON_OBJECT('schemaVersion', 1, 'method', 'MANUAL', 'lines', JSON_ARRAY(?), 'weights', JSON_OBJECT(?, 300)))",
                batch(v).get("id"), "charge|" + document(v) + "|fee1", Long.valueOf(line(v)), line(v));
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency, fx_rate) VALUES (?, 'OTHER', 100, 'USD', 40)", batch(v).get("id"));
        receive(v, mouse, 2, true);
        apply(v, rate(document(v), "50"));
        assertThat(jdbc.queryForList("SELECT fx_rate FROM batch_expenses WHERE batch_id = ? ORDER BY id", java.math.BigDecimal.class, batch(v).get("id")))
                .as("an expense a person has added has a rate of its own").usingElementComparator(java.math.BigDecimal::compareTo)
                .containsExactly(java.math.BigDecimal.valueOf(50), java.math.BigDecimal.valueOf(40));
        assertThat(costs.view(id(v)).expensesMinor()).isEqualTo(19_000);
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
        return new SupplyCorrection(SupplyCorrectionKind.QTY, line, null, null, null, null, units, null, null, null, "пересчитали", null);
    }

    private String phase(SupplyView v) {
        return jdbc.queryForObject("SELECT phase FROM supplies WHERE id = ?", String.class, id(v));
    }

    /** The shelf, its lots and the sales of the goods tell the same. */
    private void agrees(Product p, int stock) {
        assertThat(stockOf(p)).isEqualTo(stock);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(qty_left), 0) FROM stock_lots WHERE product_id = ?", Integer.class, (Object) p.getId())).isEqualTo(stock);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(i.quantity - COALESCE(a.qty, 0)), 0) FROM order_items i LEFT JOIN (SELECT order_item_id, SUM(qty) qty"
                + " FROM order_item_lots GROUP BY order_item_id) a ON a.order_item_id = i.id JOIN orders o ON o.id = i.order_id"
                + " WHERE o.status <> 'REJECTED' AND i.product_id = ?", Integer.class, (Object) p.getId())).isZero();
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
        assertThat(counters(v)).as("the order is as it was").isEqualTo("5 0 0 0 350000");
        agrees(mouse, 0);
        apply(v, price(line(v), 60_000, "UAH"));
        refused(SupplyError.NOT_RECEIVED, () -> corrections.preview(id(v), qty(line(v), 1)));
    }

    private static SupplyCorrection goods(String line, Integer units, Product instead, SupplySoldGoods... sales) {
        return new SupplyCorrection(SupplyCorrectionKind.GOODS, line, null, null, null, null, units, null, keyOf(instead), List.of(sales), "другой цвет", null);
    }

    private static String keyOf(Product p) {
        return Known.key(UuidUtil.toUuid(p.getId()), null);
    }

    /** Which lots the units of an order came from: goods, how many. */
    private int soldFrom(byte[] orderId, Product p) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(a.qty), 0) FROM order_item_lots a JOIN order_items i ON i.id = a.order_item_id"
                + " JOIN stock_lots l ON l.id = a.lot_id WHERE i.order_id = ? AND l.product_id = ?", Integer.class, orderId, p.getId());
    }

    @Test
    void theWholeLineIsOtherGoods() {
        Product black = shown(190_000);
        Product white = shown(210_000);
        SupplyView v = expected(new Bought(id(black), 5, "700.00"));
        receive(v, black, 3, false);
        long user = waiting(white);
        long lot = jdbc.queryForObject("SELECT id FROM stock_lots WHERE product_id = ?", Long.class, (Object) black.getId());

        as(OTHER);
        SupplyCorrectionPreview p = apply(v, goods(line(v), null, white));
        assertThat(p.rows()).extracting(SupplyCorrectedRow::goods, SupplyCorrectedRow::cameBefore, SupplyCorrectedRow::cameAfter)
                .containsExactlyInAnyOrder(tuple(keyOf(black), 3, 0), tuple(keyOf(white), 0, 3));
        assertThat(p.warnings()).containsExactly("QUEUE_GETS");
        as(FINANCE);
        assertThat(placeOf(user)).startsWith("HELD:");
        // the same lot: its turn and its cost have not changed
        assertThat(jdbc.queryForObject("SELECT id FROM stock_lots WHERE product_id = ?", Long.class, (Object) white.getId())).isEqualTo(lot);
        agrees(black, 0);
        agrees(white, 3);
        // the rest of the line is the right goods too
        receive(v, white, 2, true);
        agrees(white, 5);
        assertThat(receipts(v)).containsExactly("NORMAL 3 70000 0", "NORMAL 2 70000 0");
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(350_000);
    }

    @Test
    void whatIsSoldAsksWhatTheCustomerHasGot() {
        Product black = product(190_000, 4);
        Product white = shown(210_000);
        SupplyView v = expected(new Bought(id(black), 5, "700.00"));
        receive(v, black, 5, true);
        byte[] old = sell(black, 4, 9_841_005L, "+380674481005").getId();         // the stock there was before is sold first
        assertThat(soldFrom(old, black)).isEqualTo(4);
        byte[] first = sell(black, 1, 9_841_006L, "+380674481006").getId();
        byte[] second = sell(black, 1, 9_841_007L, "+380674481007").getId();
        jdbc.update("UPDATE products SET stock = stock + 1 WHERE id = ?", (Object) black.getId());
        jdbc.update("INSERT INTO stock_lots (product_id, kind, qty_in, qty_left, unit_cost_minor, created_at) VALUES (?, 'MANUAL', 1, 1, 50000, NOW())", (Object) black.getId());

        UUID a = UuidUtil.toUuid(first);
        UUID b = UuidUtil.toUuid(second);
        assertThatThrownBy(() -> corrections.preview(id(v), goods(line(v), null, white, new SupplySoldGoods(a, true)))).isInstanceOfSatisfying(
                DomainException.Conflict.class, e -> {
                    assertThat(e.getCode()).isEqualTo(SupplyError.SALE_PROOF_REQUIRED.code());
                    assertThat(e.getDetails()).containsEntry("orders", List.of(b.toString())).containsEntry("left", 4);
                });
        as(OTHER);
        refused(SupplyError.FINANCE_ONLY, () -> corrections.preview(id(v), goods(line(v), null, white, new SupplySoldGoods(a, true))));
        as(FINANCE);
        SupplyCorrectionPreview p = apply(v, goods(line(v), null, white, new SupplySoldGoods(a, true), new SupplySoldGoods(b, false)));
        assertThat(p.warnings()).containsExactly("ORDERS_NAME_OTHER_GOODS");
        agrees(black, 0);
        agrees(white, 4);
        assertThat(List.of(soldFrom(first, black), soldFrom(second, black), soldFrom(second, white))).containsExactly(1, 1, 0);
        // the second one took the unit that lay there before: it is no sale of this supply any more
        assertThat(p.sales()).singleElement().satisfies(s -> assertThat(List.of(s.orderId(), String.valueOf(s.unitsAfter()))).containsExactly(b.toString(), "0"));
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(350_000);
    }

    @Test
    void someUnitsAreOtherGoodsAndCanBePutBack() {
        Product black = shown(190_000);
        Product white = shown(60_000);
        SupplyView v = expected(new Bought(id(black), 6, "700.00"));
        receive(v, black, 5, false);
        sell(black, 2, 9_841_008L, "+380674481008");

        SupplyCorrectionPreview p = apply(v, goods(line(v), 2, white));
        assertThat(p.warnings()).containsExactly("PRICE_BELOW_PURCHASE");
        agrees(black, 1);
        agrees(white, 2);
        assertThat(receipts(v)).containsExactly("NORMAL 3 70000 0", "NORMAL 2 70000 0");
        // the line is still the black ones: the next box, the number of units and the price know which are which
        receive(v, black, 1, true);
        agrees(black, 2);
        apply(v, qty(line(v), 5));
        agrees(black, 1);
        agrees(white, 2);
        apply(v, price(line(v), 65_000, "UAH"));
        assertThat(receipts(v)).allMatch(r -> r.contains(" 65000 "));

        apply(v, new SupplyCorrection(SupplyCorrectionKind.GOODS, line(v), null, null, null, null, null, keyOf(white), keyOf(black), null, "всё-таки чёрные", null));
        agrees(black, 3);
        agrees(white, 0);
        refused(SupplyError.BAD_QUANTITY, () -> corrections.preview(id(v), goods(line(v), 6, white)));
        refused(SupplyError.PRODUCT_GONE, () -> corrections.preview(id(v), new SupplyCorrection(SupplyCorrectionKind.GOODS, line(v), null, null, null, null,
                null, null, UUID.randomUUID() + ":", null, null, null)));
    }

    @Test
    void anOrderReturnedLaterGivesBackWhatItNames() {
        Product black = shown(190_000);
        Product white = shown(190_000);
        SupplyView v = expected(new Bought(id(black), 3, "700.00"));
        receive(v, black, 3, true);
        Order sold = checkout.createOrder(checkout(9_841_009L, "+380674481009", black, 1));
        apply(v, goods(line(v), null, white, new SupplySoldGoods(UuidUtil.toUuid(sold.getId()), true)));
        agrees(black, 0);
        agrees(white, 2);
        lifecycle.reject(sold.getId(), "передумал", true);
        agrees(black, 1);
        agrees(white, 2);
        assertThat(receipts(v)).containsExactly("NORMAL 1 70000 0", "NORMAL 2 70000 0");
    }

    @Test
    void aBoxIsTakenBackWithItsCorrectedGoods() {
        // cards are gone through by id: the answer must not depend on which of the two is first
        takenBack(true);
        takenBack(false);
    }

    private void takenBack(boolean boughtIsFirst) {
        Product black = shown(190_000);
        Product white = shown(190_000);
        if (id(black).compareTo(id(white)) < 0 != boughtIsFirst) {
            Product p = black;
            black = white;
            white = p;
        }
        SupplyView v = expected(new Bought(id(black), 3, "700.00"));
        receive(v, black, 3, true);
        apply(v, goods(line(v), 1, white));
        long box = jdbc.queryForObject("SELECT id FROM supply_boxes WHERE supply_id = ?", Long.class, id(v));
        takingBack.box(id(v), box, key(), version(v), "не та коробка");
        agrees(black, 0);
        agrees(white, 0);
        assertThat(receipts(v)).isEmpty();
        receive(v, black, 3, true);
        agrees(black, 3);
    }

    @Test
    void anotherVariantOfTheSameCard() {
        Product mouse = withVariants("чёрный", "белый");
        UUID card = UuidUtil.toUuid(mouse.getId());
        String black = Known.key(card, UUID.fromString(variant(mouse, "чёрный")));
        String white = Known.key(card, UUID.fromString(variant(mouse, "белый")));
        SupplyView v = expected(new Bought(black, 3, "700.00"));
        long box = open(v);
        count(v, box, black, 3, null, 0);
        agree(v, box, black, Way.KEEP, null);
        post(v, box, true);
        apply(v, new SupplyCorrection(SupplyCorrectionKind.GOODS, line(v), null, null, null, null, 2, null, white, null, "другой цвет", null));
        assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', v.name, v.stock, SUM(l.qty_left)) FROM product_variants v JOIN stock_lots l ON l.variant_id = v.id"
                + " WHERE v.product_id = ? GROUP BY v.id, v.name, v.stock", String.class, (Object) mouse.getId())).containsExactlyInAnyOrder("чёрный 1 1", "белый 2 2");
        assertThat(stockOf(mouse)).isEqualTo(3);
    }

    @Test
    void anExpenseOfUnitsThatNeverCameIsNotLost() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "700.00"), new Bought(id(pad), 2, "700.00"));
        long box = open(v);
        for (Product p : List.of(mouse, pad)) {
            count(v, box, id(p), 2, null, 0);
        }
        for (Product p : List.of(mouse, pad)) {
            agree(v, box, id(p), Way.KEEP, null);
        }
        post(v, box, true);
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch(v).get("id"));
        jdbc.update("INSERT INTO batch_expenses (batch_id, batch_item_id, kind, amount_minor, currency) SELECT batch_id, id, 'OTHER', 900, 'UAH'"
                + " FROM preorder_batch_items WHERE batch_id = ? AND product_id = ?", batch(v).get("id"), mouse.getId());
        long all = costs.view(id(v)).purchaseMinor();
        apply(v, qty(line(v), 0));
        agrees(mouse, 0);
        agrees(pad, 2);
        // they are expected again, and the money for them is on the way with them
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(all);
        assertThat(costs.view(id(v)).expensesMinor()).isEqualTo(900);
        receive(v, mouse, 2, true);
        assertThat(jdbc.queryForObject("SELECT SUM(manual_extra_minor * 1) FROM preorder_batch_items WHERE batch_id = ? AND product_id = ?", Long.class,
                batch(v).get("id"), mouse.getId())).isEqualTo(900);
    }

    @Test
    void promisedUnitsAreNotGivenToOtherGoods() {
        Product black = shown(190_000);
        waiting(black);
        SupplyView v = expected(new Bought(id(black), 2, "700.00"));
        receive(v, black, 2, true);
        Product white = shown(190_000);
        refused(SupplyError.HOLD_CONFLICT, () -> corrections.preview(id(v), goods(line(v), null, white)));
        apply(v, goods(line(v), 1, white));
        agrees(black, 1);
        agrees(white, 1);
    }

    private String counters(SupplyView v) {
        return jdbc.queryForObject("SELECT CONCAT_WS(' ', qty_ordered, qty_received, qty_closed, qty_grown, net_uah_minor) FROM supply_lines WHERE id = ?", String.class, line(v));
    }

    @Test
    void unitsThatWereGivenUpComeAfterAllAndAreNotBoughtAgain() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 5, "700.00"));
        receive(v, mouse, 3, false);
        cancelling.cancel(id(v), key(), version(v), List.of(), null, "не отправит", cancelling.preview(id(v), List.of()).token());
        assertThat(counters(v)).isEqualTo("5 3 2 0 350000");

        as(OTHER);
        assertThat(apply(v, qty(line(v), 4)).warnings()).containsExactly("CLOSED_CAME");
        assertThat(counters(v)).isEqualTo("5 4 1 0 350000");
        assertThat(phase(v)).isEqualTo("RECEIVED");
        agrees(mouse, 4);
        as(FINANCE);
        cancelling.restore(id(v), key(), version(v), 1);
        assertThat(counters(v)).as("only the one that is still given up").isEqualTo("5 4 0 0 350000");
        assertThat(phase(v)).isEqualTo("PARTIAL");
    }

    @Test
    void whatACorrectionHasBoughtAnotherOneTakesBack() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        jdbc.update("UPDATE supply_lines SET net_uah_minor = 210002, net_fx_minor = 210002 WHERE supply_id = ?", id(v));
        receive(v, mouse, 3, false);
        apply(v, qty(line(v), 5));
        assertThat(counters(v)).isEqualTo("5 5 0 2 350002");
        assertThat(apply(v, qty(line(v), 4)).warnings()).containsExactly("LINE_SHRINKS");
        assertThat(apply(v, qty(line(v), 2)).warnings()).containsExactly("LINE_SHRINKS", "EXPECTED_AGAIN");
        assertThat(counters(v)).isEqualTo("3 2 0 0 210002");
        assertThat(phase(v)).isEqualTo("PARTIAL");
        agrees(mouse, 2);
        receive(v, mouse, 1, false);
        assertThat(costs.view(id(v)).purchaseMinor()).as("to the kopeck").isEqualTo(210_002);
    }

    @Test
    void unitsThatAreAddedNeedThePriceToBeAgreedTo() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "700.00"));
        receive(v, mouse, 2, false);
        SupplyCorrection c = qty(line(v), 3);
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        assertThat(List.of(p.price().priceMinor(), p.price().suggestedMinor())).containsExactly(190_000L, 140_000L);
        refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, () -> corrections.apply(id(v), key(), version(v), c, p.token()));
        agrees(mouse, 2);
        jdbc.update("UPDATE products SET price_minor = 200000, price_version = price_version + 1 WHERE id = ?", (Object) mouse.getId());
        refused(SupplyError.PRICE_BASIS_CHANGED, () -> corrections.apply(id(v), key(), version(v), priced(c, p, Way.KEEP, null), p.token()));

        as(OTHER);
        SupplyCorrectionPreview q = corrections.preview(id(v), c);
        assertThat(Arrays.asList(q.price().suggestedMinor(), q.price().unitMinor())).containsOnlyNulls();
        refused(SupplyError.FINANCE_ONLY, () -> corrections.apply(id(v), key(), version(v), priced(c, q, Way.SUGGESTED, null), q.token()));
        as(FINANCE);
        corrections.apply(id(v), key(), version(v), priced(c, q, Way.MANUAL, 210_000L), q.token());
        assertThat(priceOf(mouse)).isEqualTo(210_000);
        agrees(mouse, 3);
        assertThat(corrections.preview(id(v), qty(line(v), 1)).price()).as("nothing gets on the shelf").isNull();

        takingBack.box(id(v), Long.parseLong(queries.one(id(v)).boxes().getLast().id()), key(), version(v), "не та коробка");
        assertThat(priceOf(mouse)).as("somebody has changed it between the box and the correction").isEqualTo(200_000);
        agrees(mouse, 0);
    }

    @Test
    void aPriceBelowThePurchaseIsToldOnlyToThoseWhoMaySeeThePurchase() {
        Product black = shown(190_000);
        Product cheap = shown(60_000);
        SupplyView v = expected(new Bought(id(black), 3, "700.00"));
        receive(v, black, 3, true);
        SupplyCorrection c = goods(line(v), 1, cheap);
        assertThat(corrections.preview(id(v), c).warnings()).containsExactly("PRICE_BELOW_PURCHASE");
        as(OTHER);
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        assertThat(p.warnings()).isEmpty();
        assertThat(p.price().unitMinor()).isNull();
        assertThat(corrections.apply(id(v), key(), version(v), priced(c, p, Way.KEEP, null), p.token()).warnings()).isEmpty();
    }

    @Test
    void otherGoodsGetOnTheShelfForAPriceThatIsAgreedTo() {
        Product black = shown(190_000);
        Product white = shown(60_000);
        SupplyView v = expected(new Bought(id(black), 3, "700.00"));
        receive(v, black, 3, false);
        SupplyCorrection c = goods(line(v), 2, white);
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        assertThat(List.of(p.price().priceMinor(), p.price().suggestedMinor(), p.price().unitMinor())).containsExactly(60_000L, 140_000L, 70_000L);
        refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, () -> corrections.apply(id(v), key(), version(v), c, p.token()));
        agrees(white, 0);
        corrections.apply(id(v), key(), version(v), priced(c, p, Way.SUGGESTED, null), p.token());
        assertThat(priceOf(white)).isEqualTo(140_000);
        assertThat(priceOf(black)).isEqualTo(190_000);
        agrees(white, 2);

        takingBack.box(id(v), Long.parseLong(queries.one(id(v)).boxes().getLast().id()), key(), version(v), "не та коробка");
        assertThat(priceOf(white)).as("the price goes back with the box").isEqualTo(60_000);
        agrees(white, 0);
        agrees(black, 0);
    }

    @Test
    void moreUnitsOfABoxOfTheOldScreen() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "700.00"));
        receive(v, mouse, 2, false);
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch(v).get("id"));
        jdbc.update("UPDATE supply_boxes SET state = 'LEGACY', price_checks = NULL, discrepancies = JSON_OBJECT('schemaVersion', 1, 'items', JSON_ARRAY(),"
                + " 'decisions', JSON_ARRAY(), 'prices', JSON_ARRAY()) WHERE supply_id = ?", id(v));
        apply(v, qty(line(v), 3));
        agrees(mouse, 3);
        assertThat(counters(v)).isEqualTo("3 3 0 1 210000");
    }

    @Test
    void whatWasBoughtByACorrectionIsTakenBackOnlyWithItsOwnUnits() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 5, "700.00"));
        receive(v, mouse, 3, false);
        receive(v, mouse, 2, false);
        apply(v, qty(line(v), 7));
        List<String> boxes = queries.one(id(v)).boxes().stream().map(b -> b.id()).toList();
        takingBack.box(id(v), Long.parseLong(boxes.getFirst()), key(), version(v), "не та коробка");
        assertThat(counters(v)).as("the first three are expected again").isEqualTo("7 4 0 2 490000");
        as(OTHER);
        refused(SupplyError.FINANCE_ONLY, () -> corrections.preview(id(v), qty(line(v), 3)));
        as(FINANCE);
        takingBack.box(id(v), Long.parseLong(boxes.getLast()), key(), version(v), "и эта");
        assertThat(counters(v)).isEqualTo("5 0 0 0 350000");
        receive(v, mouse, 5, false);
        agrees(mouse, 5);
    }

    @Test
    void aLotThatHoldsMoreThanHasComeGivesOnlyWhatHasCome() {
        Product black = shown(190_000);
        Product white = shown(190_000);
        SupplyView v = expected(new Bought(id(black), 5, "700.00"));
        receive(v, black, 5, true);
        jdbc.update("UPDATE stock_lots SET qty_in = 7, qty_left = 7 WHERE product_id = ?", (Object) black.getId());
        jdbc.update("UPDATE products SET stock = 7 WHERE id = ?", (Object) black.getId());
        apply(v, goods(line(v), null, white));
        agrees(black, 2);
        agrees(white, 5);
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(350_000);
        apply(v, price(line(v), 65_000, "UAH"));
        assertThat(costs.view(id(v)).purchaseMinor()).isEqualTo(325_000);
    }

    @Test
    void theBoxGivesThePriceBackToGoodsThatWereNotInIt() {
        Product black = shown(190_000);
        Product white = shown(180_000);
        SupplyView v = expected(new Bought(id(black), 2, "700.00"));
        long box = open(v);
        count(v, box, id(black), 2, null, 0);
        agree(v, box, id(black), Way.MANUAL, 215_000L);
        post(v, box, true);
        apply(v, goods(line(v), null, white));
        assertThat(priceOf(black)).isEqualTo(215_000);
        takingBack.box(id(v), box, key(), version(v), "не та коробка");
        assertThat(List.of(priceOf(black), priceOf(white))).containsExactly(190_000L, 180_000L);
        agrees(black, 0);
        agrees(white, 0);
    }

    @Test
    void closedExpensesStayClosedWhenNothingIsCorrected() {
        Product black = shown(190_000);
        Product white = shown(190_000);
        SupplyView v = expected(new Bought(id(black), 1, "700.00"));
        receive(v, black, 1, true);
        UUID sold = UuidUtil.toUuid(sell(black, 1, 9_841_010L, "+380674481010").getId());
        SupplyCostCommand close = new SupplyCostCommand(SupplyCostAction.CLOSE, null, null, false, false, null);
        costs.apply(id(v), key(), version(v), close, costs.preview(id(v), close).token());
        long at = version(v);
        SupplyCorrection c = goods(line(v), null, white, new SupplySoldGoods(sold, true));
        SupplyCorrectionPreview p = corrections.preview(id(v), c);
        corrections.apply(id(v), key(), at, c, p.token());
        assertThat(version(v)).isEqualTo(at);
        assertThat(batch(v)).containsEntry("costs_final", true);
    }
}
