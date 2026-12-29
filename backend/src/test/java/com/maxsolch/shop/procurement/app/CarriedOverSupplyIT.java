package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The version before stays able to take over: a supply it knows is received by it once or not at all. And a supply that was on the
 * way when the new section came is received here with its own expenses.
 */
class CarriedOverSupplyIT extends AbstractSupplyReceivingIT {

    @Autowired
    private CostingService costing;
    @Autowired
    private PreorderBatchRepository batches;
    @Autowired
    private PreorderBatchItemRepository items;
    @Autowired
    private SupplyTakingBack takingBack;

    /** As V130 leaves an order of the old screen: plan rows with prices in the currency of the batch. */
    private SupplyView carriedOver(Product a, Product b) {
        SupplyView v = expected(new Bought(id(a), 3, "400.00"), new Bought(id(b), 1, "200.00"));
        long batch = batchId(v);
        jdbc.update("UPDATE supplies SET details = JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON)) WHERE id = ?", id(v));
        jdbc.update("UPDATE preorder_batches SET currency = 'USD', fx_rate = 40, cost_allocation = 'BY_VALUE' WHERE id = ?", batch);
        jdbc.update("INSERT INTO preorder_batch_items (batch_id, product_id, qty_ordered, unit_price_fx, supply_line_id)"
                + " SELECT ?, product_id, qty_ordered, unit_fx_minor / 40, id FROM supply_lines WHERE supply_id = ?", batch, id(v));
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency) VALUES (?, 'FREIGHT', 14000, 'UAH')", batch);
        jdbc.update("INSERT INTO batch_expenses (batch_id, batch_item_id, kind, amount_minor, currency)"
                + " SELECT batch_id, id, 'OTHER', 900, 'UAH' FROM preorder_batch_items WHERE batch_id = ? AND product_id = ?", batch, a.getId());
        return queries.one(id(v));
    }

    private long batchId(SupplyView v) {
        return ((Number) batch(v).get("id")).longValue();
    }

    /** The version before receives a batch only while it is on its way. */
    private void refusedBefore(SupplyView v) {
        assertThat(batch(v)).containsEntry("status", "ARRIVED");
    }

    /** «Приехала» of the version before, after a step back to it: the batch and its lines, without the boxes of the supply. */
    private void receivedBefore(SupplyView v) {
        jdbc.update("UPDATE preorder_batch_items SET qty_arrived = qty_ordered WHERE batch_id = ?", batchId(v));
        jdbc.update("UPDATE preorder_batches SET status = 'ARRIVED', arrived_at = UTC_TIMESTAMP(6) WHERE id = ?", batchId(v));
    }

    private BatchCost.Result money(long batch) {
        return costing.compute(batches.findById(batch).orElseThrow(),
                items.findByBatchIdOrderByIdAsc(batch).stream().filter(i -> !i.plan()).toList());
    }

    private List<String> receipts(SupplyView v) {
        return jdbc.queryForList("SELECT CONCAT_WS(' ', receipt_kind, qty_arrived, unit_price_fx, manual_extra_minor) FROM preorder_batch_items"
                + " WHERE batch_id = ? ORDER BY id", String.class, batchId(v));
    }

    @Test
    void theVersionBeforeCannotReceiveAPartlyReceivedSupplyAgain() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "496.62"));
        long box = open(v);
        count(v, box, id(mouse), 2, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);

        refusedBefore(v);

        assertThat(stockOf(mouse)).isEqualTo(2);
    }

    @Test
    void theFirstBoxTurnsThePlanIntoReceiptsAndTheSecondOneBringsItsShareOfTheExpenses() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = carriedOver(mouse, pad);
        long batch = batchId(v);

        long first = open(v);
        assertThat(boxes.sheet(id(v), first).rows()).hasSize(2);
        count(v, first, id(mouse), 2, null, 0);
        agree(v, first, id(mouse), Way.KEEP, null);
        assertThat(batch(v)).containsEntry("status", "ORDERED").containsEntry("currency", "USD");
        post(v, first, true);

        assertThat(batch(v)).containsEntry("status", "ARRIVED").containsEntry("currency", "UAH").containsEntry("cost_allocation", "MANUAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM preorder_batches WHERE id = ?", Long.class, batch)).isEqualTo(1);
        // 140 ₴ by value: 1 200 of 1 400 is the mice, two of three have come; 9 ₴ were paid for the mice alone
        assertThat(receipts(v)).containsExactly("LEGACY_PLAN 0 1000", "LEGACY_PLAN 0 500", "NORMAL 2 40000 8600");
        assertThat(stockOf(mouse)).isEqualTo(2);
        refusedBefore(v);
        assertThat(stockOf(mouse)).isEqualTo(2);

        long second = open(v);
        count(v, second, id(mouse), 1, null, 0);
        count(v, second, id(pad), 1, null, 0);
        agree(v, second, id(mouse), Way.KEEP, null);
        agree(v, second, id(pad), Way.KEEP, null);
        post(v, second, false);

        // the goods of one box are booked in the order of their ids
        assertThat(receipts(v)).containsExactlyInAnyOrder("LEGACY_PLAN 0 1000", "LEGACY_PLAN 0 500", "NORMAL 2 40000 8600", "NORMAL 1 40000 4300", "NORMAL 1 20000 2000");
        BatchCost.Result money = money(batch);
        assertThat(List.of(money.purchaseMinor(), money.expensesMinor(), money.unassignedMinor())).containsExactly(140_000L, 14_900L, 0L);
        assertThat(money.problems()).isEmpty();
    }

    @Test
    void takingTheBoxBackReturnsTheExpensesToTheUnitsOnTheWay() {
        Product mouse = shown(190_000);
        SupplyView v = carriedOver(mouse, shown(80_000));
        long box = open(v);
        count(v, box, id(mouse), 3, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        assertThat(money(batchId(v)).unassignedMinor()).isEqualTo(2_000);

        takingBack.box(id(v), box, key(), version(v), "не та коробка");

        assertThat(stockOf(mouse)).isZero();
        assertThat(receipts(v)).containsExactly("LEGACY_PLAN 0 1000", "LEGACY_PLAN 0 500");
        assertThat(money(batchId(v)).unassignedMinor()).isEqualTo(14_900);
        refusedBefore(v);
        assertThat(boxes.sheet(id(v), open(v)).rows()).hasSize(2);
    }

    @Test
    void oneReceivedByTheVersionBeforeIsNotReceivedHereAgain() {
        Product mouse = shown(190_000);
        SupplyView v = carriedOver(mouse, shown(80_000));
        long box = open(v);                                    // a count that was not finished changes nothing
        count(v, box, id(mouse), 3, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        String token = receiving.compare(id(v), box, true).token();

        receivedBefore(v);

        refused(SupplyError.RECEIVED_BEFORE, () -> receiving.post(id(v), box, key(), version(v), token, true));
        assertThat(stockOf(mouse)).isZero();
    }

    @Test
    void withoutAPriceOrARateTheBoxWaits() {
        SupplyView v = carriedOver(shown(190_000), shown(80_000));
        jdbc.update("UPDATE supply_lines SET net_uah_minor = NULL WHERE supply_id = ?", id(v));

        refused(SupplyError.OPEN_QUESTIONS, () -> boxes.open(id(v), key(), version(v), null));
    }
}
