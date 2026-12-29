package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** «Строка из другой поставки»: the cost follows the line, the shelf and the orders do not notice. */
class SupplyReassigningIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyReassigning reassigning;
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
    private SupplyCancelling cancelling;
    @Autowired
    private SupplyCorrections corrections;
    @Autowired
    private CacheManager caches;

    private long line(SupplyView v, Product p) {
        return jdbc.queryForObject("SELECT id FROM supply_lines WHERE supply_id = ? AND product_id = ? AND line_state = 'ACTIVE'", Long.class, id(v), p.getId());
    }

    private void receive(SupplyView v, boolean finished, Product... goods) {
        long box = open(v);
        for (Product p : goods) {
            count(v, box, id(p), 2, null, 0);
        }
        for (Product p : goods) {
            agree(v, box, id(p), Way.KEEP, null);
        }
        post(v, box, finished);
    }

    private void paid(SupplyView v, long minor) {
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency) VALUES (?, 'FREIGHT', ?, 'UAH')", batch(v).get("id"), minor);
    }

    private String lots(Product p) {
        return jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT_WS(' ', id, qty_in, qty_left, IFNULL(fifo_origin_id, '-'), created_at) ORDER BY id) FROM stock_lots"
                + " WHERE product_id = ?", String.class, (Object) p.getId());
    }

    private SupplyRegrouped move(SupplyView from, SupplyView to, Product p) {
        SupplyCorrectionPreview seen = reassigning.preview(id(from), line(from, p), id(to));
        return reassigning.apply(id(from), key(), version(from), line(from, p), id(to), version(to), seen.token(), "китаец положил в другую");
    }

    @Test
    void theLineGoesWithItsPurchaseAndSales() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 2, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        paid(a, 40_000);
        paid(b, 80_000);
        receive(a, true, mouse, pad);
        receive(b, true, other);
        Order sold = checkout.createOrder(checkout(9_842_001L, "+380674482001", mouse, 1));
        payments.markPaid(sold.getId(), sold.getTotalMinor());
        caches.getCache("metricsFacts").clear();
        String shelf = lots(mouse);

        // delivery per unit: 400 / 4 = 100 there, 800 / 4 = 200 here; the pad now has all 400 of its supply
        SupplyCorrectionPreview p = reassigning.preview(id(a), line(a, mouse), id(b));
        assertThat(p.sales()).containsExactly(new SupplyCorrectedSale(UuidUtil.toUuid(sold.getId()).toString(), 1, 1, 110_000L, 100_000L));
        assertThat(p.warnings()).containsExactly("EXPENSES_STAY");
        assertThat(p.rows()).allMatch(r -> r.cameBefore() == r.cameAfter());
        assertThat(costs.view(id(a)).purchaseMinor()).isEqualTo(280_000);          // only seen, not done

        long moved = line(a, mouse);
        UUID key = key();
        long va = version(a);
        long vb = version(b);
        SupplyRegrouped done = reassigning.apply(id(a), key, va, moved, id(b), vb, p.token(), "китаец положил в другую");
        assertThat(reassigning.apply(id(a), key, va, moved, id(b), vb, p.token(), "китаец положил в другую")).isEqualTo(done);
        assertThat(line(b, mouse)).isEqualTo(moved);
        assertThat(lots(mouse)).isEqualTo(shelf);
        assertThat(stockOf(mouse)).isEqualTo(1);
        assertThat(costs.view(id(a)).purchaseMinor()).isEqualTo(140_000);
        assertThat(costs.view(id(b)).purchaseMinor()).isEqualTo(280_000);
        assertThat(jdbc.queryForList("SELECT manual_extra_minor FROM preorder_batch_items WHERE batch_id = ? ORDER BY id", Long.class, batch(a).get("id")))
                .containsExactly(40_000L);
        assertThat(jdbc.queryForList("SELECT manual_extra_minor FROM preorder_batch_items WHERE batch_id = ? ORDER BY id", Long.class, batch(b).get("id")))
                .containsExactly(40_000L, 40_000L);
        // the order it is printed on says where it went, and both supplies remember it
        assertThat(jdbc.queryForObject("SELECT p.supply_id FROM supply_lines l JOIN supply_lines p ON p.id = l.parent_id WHERE l.id = ? AND p.line_state = 'SPLIT'",
                Long.class, moved)).isEqualTo(id(a));
        for (SupplyView v : List.of(a, b)) {
            assertThat(history.page(id(v), null).items().getFirst().correction()).satisfies(c ->
                    assertThat(List.of(c.kind(), c.was(), c.became(), String.valueOf(c.units()))).containsExactly("SUPPLY", String.valueOf(id(a)), String.valueOf(id(b)), "2"));
        }
        // the box it came in is no longer only of its supply
        long box = jdbc.queryForObject("SELECT id FROM supply_boxes WHERE supply_id = ?", Long.class, id(a));
        refused(SupplyError.HAS_DEPENDENCIES, () -> takingBack.box(id(a), box, key(), version(a), "ошибка"));

        move(b, a, mouse);
        assertThat(lots(mouse)).isEqualTo(shelf);
        assertThat(costs.view(id(a)).purchaseMinor()).isEqualTo(280_000);
        assertThat(costs.view(id(b)).purchaseMinor()).isEqualTo(140_000);
    }

    private String shares(SupplyView v) {
        return jdbc.queryForObject("SELECT GROUP_CONCAT(manual_extra_minor ORDER BY id) FROM preorder_batch_items WHERE batch_id = ?", String.class, batch(v).get("id"));
    }

    @Test
    void theLineComesBackToItsOrderWithItsCharges() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 2, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        receive(a, true, mouse, pad);
        receive(b, true, other);
        String order = "SELECT GROUP_CONCAT(CONCAT_WS(' ', id, document_id, source_key, position_no, line_state, IFNULL(parent_id, '-')) ORDER BY id) FROM supply_lines WHERE supply_id = ?";
        String was = jdbc.queryForObject(order, String.class, id(a));
        long document = jdbc.queryForObject("SELECT document_id FROM supply_lines WHERE id = ?", Long.class, line(a, mouse));
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency, allocation_data) VALUES (?, 'DOMESTIC', 8000, 'UAH',"
                + " JSON_OBJECT('schemaVersion', 1, 'method', 'BY_VALUE', 'lines', JSON_ARRAY(), 'weights', JSON_OBJECT(), 'document', ?))", batch(a).get("id"), document);

        move(a, b, mouse);
        assertThat(shares(a)).isEqualTo("8000");
        move(b, a, mouse);
        assertThat(shares(a)).isEqualTo("4000,4000");
        assertThat(jdbc.queryForObject(order, String.class, id(a))).as("the order is as it was").isEqualTo(was);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_documents WHERE supply_id = ? AND state <> 'EXCLUDED'", Integer.class, id(b))).isEqualTo(1);

        move(a, b, mouse);                              // and once more
        move(b, a, mouse);
        assertThat(jdbc.queryForObject(order, String.class, id(a))).isEqualTo(was);
        assertThat(shares(a)).isEqualTo("4000,4000");
    }

    @Test
    void whatIsStillExpectedGoesWithIt() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 5, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        receive(a, false, mouse, pad);
        refused(SupplyError.WRONG_PHASE, () -> reassigning.preview(id(a), line(a, mouse), id(b)));       // nothing of it has come
        receive(b, true, other);

        move(a, b, mouse);
        assertThat(jdbc.queryForList("SELECT phase FROM supplies WHERE id IN (?, ?) ORDER BY id", String.class, id(a), id(b))).containsExactly("RECEIVED", "PARTIAL");
        long box = open(b);
        count(b, box, id(mouse), 3, null, 0);
        agree(b, box, id(mouse), Way.KEEP, null);
        post(b, box, true);
        assertThat(stockOf(mouse)).isEqualTo(5);
        assertThat(costs.view(id(b)).purchaseMinor()).isEqualTo(490_000);
    }

    @Test
    void aSupplyOfTheOldScreenIsCountedInHryvniasThen() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 2, "800.00"), new Bought(id(pad), 2, "400.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        receive(a, true, mouse, pad);
        receive(b, true, other);
        jdbc.update("UPDATE preorder_batches SET currency = 'USD', fx_rate = 40 WHERE id = ?", batch(a).get("id"));
        jdbc.update("UPDATE preorder_batch_items SET unit_price_fx = unit_price_fx / 40, receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch(a).get("id"));

        move(a, b, mouse);
        assertThat(batch(a).get("currency")).isEqualTo("UAH");
        assertThat(costs.view(id(a)).purchaseMinor()).isEqualTo(80_000);
        assertThat(costs.view(id(b)).purchaseMinor()).isEqualTo(300_000);
    }

    /** The units of the old screen have no numbers; the next box needs them on both sides, whatever the currency was. */
    @Test
    void theNextBoxIsReceivedAfterGoodsOfTheOldScreenHaveMoved() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView old = expected(new Bought(id(mouse), 2, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView now = expected(new Bought(id(other), 5, "700.00"));
        receive(old, true, mouse, pad);
        receive(now, false, other);
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch(old).get("id"));

        move(old, now, mouse);
        rest(now, other);
        assertThat(costs.view(id(now)).purchaseMinor()).isEqualTo(490_000);
    }

    @Test
    void whatIsStillExpectedIsReceivedInASupplyOfTheOldScreen() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView now = expected(new Bought(id(mouse), 5, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView old = expected(new Bought(id(other), 2, "700.00"));
        receive(now, false, mouse, pad);
        receive(old, true, other);
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'LEGACY', unit_from = NULL WHERE batch_id = ?", batch(old).get("id"));

        move(now, old, mouse);
        rest(old, mouse);
        assertThat(costs.view(id(old)).purchaseMinor()).isEqualTo(490_000);
    }

    /** Three more of the goods come, and that is all. */
    private void rest(SupplyView v, Product p) {
        long box = open(v);
        count(v, box, id(p), 3, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);
        assertThat(stockOf(p)).isEqualTo(5);
    }

    @Test
    void whatWasGivenUpAndCameInAnotherSupplyIsNotExpectedAgain() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 4, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        receive(a, false, mouse, pad);
        receive(b, true, other);
        cancelling.cancel(id(a), key(), version(a), List.of(), null, false, "не отправит", cancelling.preview(id(a), List.of()).token());
        move(a, b, mouse);
        came(b, mouse, 3);
        move(b, a, mouse);
        cancelling.restore(id(a), key(), version(a), 1);
        assertThat(closed(a, mouse)).isEqualTo("4 3 0");

        cancelling.cancel(id(a), key(), version(a), List.of(), null, false, "не отправит", cancelling.preview(id(a), List.of()).token());
        move(a, b, mouse);
        came(b, mouse, 4);
        move(b, a, mouse);
        refused(SupplyError.ALREADY_RESOLVED, () -> cancelling.restore(id(a), key(), version(a), 2));
        assertThat(closed(a, mouse)).isEqualTo("4 4 0");
        assertThat(stockOf(mouse)).isEqualTo(4);
    }

    private String closed(SupplyView v, Product p) {
        return jdbc.queryForObject("SELECT CONCAT_WS(' ', qty_ordered, qty_received, qty_closed) FROM supply_lines WHERE id = ?", String.class, line(v, p));
    }

    private void came(SupplyView v, Product p, int units) {
        String line = String.valueOf(line(v, p));
        SupplyCorrectionPreview seen = corrections.preview(id(v), qty(line, units, null));
        corrections.apply(id(v), key(), version(v), qty(line, units, new SupplyPriceChoice(id(p).toString(), Way.KEEP, null, seen.price().seen())), seen.token());
    }

    private static SupplyCorrection qty(String line, int units, SupplyPriceChoice price) {
        return new SupplyCorrection(SupplyCorrectionKind.QTY, line, null, null, null, null, units, null, null, null, "пересчитали", price);
    }

    @Test
    void whatCannotBeMoved() {
        Product mouse = shown(190_000);
        Product pad = shown(190_000);
        Product other = shown(190_000);
        SupplyView a = expected(new Bought(id(mouse), 2, "700.00"), new Bought(id(pad), 2, "700.00"));
        SupplyView b = expected(new Bought(id(other), 2, "700.00"));
        long box = open(a);
        count(a, box, id(mouse), 2, null, 0);
        count(a, box, id(pad), 0, null, 0);
        agree(a, box, id(mouse), Way.KEEP, null);
        post(a, box, false);
        receive(b, true, other);
        refused(SupplyError.NOT_RECEIVED, () -> reassigning.preview(id(a), line(a, pad), id(b)));
        refused(SupplyError.NOTHING_LEFT, () -> reassigning.preview(id(b), line(b, other), id(a)));
        refused(SupplyError.VALIDATION, () -> reassigning.preview(id(a), line(a, mouse), id(a)));
        // an expense that was entered for this very line
        jdbc.update("INSERT INTO batch_expenses (batch_id, batch_item_id, kind, amount_minor, currency) SELECT batch_id, id, 'OTHER', 900, 'UAH'"
                + " FROM preorder_batch_items WHERE batch_id = ?", batch(a).get("id"));
        jdbc.update("UPDATE preorder_batch_items SET receipt_kind = 'LEGACY' WHERE batch_id = ?", batch(a).get("id"));
        refused(SupplyError.HAS_DEPENDENCIES, () -> reassigning.preview(id(a), line(a, mouse), id(b)));
        as(OTHER);
        refused(SupplyError.FINANCE_ONLY, () -> reassigning.preview(id(a), line(a, mouse), id(b)));
    }
}
