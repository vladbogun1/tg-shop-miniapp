package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.it.AbstractMysqlIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What is still expected is told by the supply, once and only while it is expected; what came is told by the receipts. */
class BatchCatalogIT extends AbstractMysqlIT {

    @Autowired
    BatchCatalog batches;
    @Autowired
    CostingService costing;

    @Test
    void aFixedSupplyBringsItsLines_andAnOldPlanUnderItIsNotCountedTwice() {
        Product p = product(10_000, 1);
        long batch = batch("ORDERED", true);
        item(batch, p, 3, null, null, null);
        supply(batch, "FIXED", p, 3, 0, 0, 0);

        assertThat(coming(p)).containsExactly(batch);
        assertThat(batches.publicLines(p.getId())).hasSize(1);
        assertThat(batches.goodsOf(batch)).hasSize(1);
    }

    @Test
    void aBatchWithoutASupplyIsReadFromItsOwnLines() {
        Product p = product(10_000, 1);
        long batch = batch("IN_TRANSIT", true);
        item(batch, p, 3, null, null, null);

        assertThat(coming(p)).containsExactly(batch);
        assertThat(batches.goodsOf(batch)).hasSize(1);
    }

    @Test
    void afterTheFirstBoxTheRestIsStillOnTheWay_andNothingWhenAllCame() {
        Product p = product(10_000, 1);
        long rest = batch("ARRIVED", true);
        supply(rest, "PARTIAL", p, 5, 2, 1, 1);
        long done = batch("ARRIVED", true);
        supply(done, "PARTIAL", p, 5, 3, 1, 1);
        long received = batch("ARRIVED", true);
        supply(received, "RECEIVED", p, 5, 3, 0, 0);
        long byTheOldVersion = batch("ARRIVED", true);
        supply(byTheOldVersion, "FIXED", p, 5, 0, 0, 0);

        assertThat(coming(p)).containsExactly(rest);
        assertThat(batches.partlyArrived(rest)).isTrue();
        assertThat(batches.partlyArrived(received)).isFalse();
    }

    @Test
    void aClosedPreorderIsSeenByAdminsOnly() {
        Product p = product(10_000, 1);
        long batch = batch("ORDERED", false);
        supply(batch, "FIXED", p, 3, 0, 0, 0);

        assertThat(coming(p)).containsExactly(batch);
        assertThat(batches.publicLines(p.getId())).isEmpty();
    }

    @Test
    void unitsAreCountedOnTheDayTheirBoxCame_withoutTheDamagedOnes() {
        Product p = product(10_000, 1);
        Instant first = Instant.parse("2031-01-05T10:00:00Z");
        Instant second = Instant.parse("2031-01-20T10:00:00Z");
        long batch = batch("ARRIVED", true);
        jdbc.update("UPDATE preorder_batches SET arrived_at = ? WHERE id = ?", Timestamp.from(first), batch);
        item(batch, p, 4, 4, "NORMAL", first);
        item(batch, p, 2, 2, "REPLACEMENT", second);
        item(batch, p, 1, 1, "DAMAGED", second);
        item(batch, p, 9, 0, "LEGACY_PLAN", null);

        assertThat(batches.arrivedUnitsBetween(first, first.plusSeconds(60))).isEqualTo(4);
        assertThat(batches.arrivedUnitsBetween(second, second.plusSeconds(60))).isEqualTo(2);
        assertThat(batches.receiptsOf(batch)).hasSize(3);
        assertThat(costing.money(batch).lines()).hasSize(3);
    }

    private List<Long> coming(Product p) {
        return batches.onTheWay().stream().filter(l -> Arrays.equals(l.productId(), p.getId()))
                .map(l -> l.batch().getId()).toList();
    }

    private long batch(String status, boolean open) {
        jdbc.update("INSERT INTO preorder_batches (title, status, currency, preorder_open) VALUES ('IT', ?, 'UAH', ?)", status, open);
        return last("preorder_batches");
    }

    private void item(long batch, Product p, int ordered, Integer arrived, String kind, Instant at) {
        jdbc.update("INSERT INTO preorder_batch_items (batch_id, product_id, qty_ordered, qty_arrived, unit_price_fx, receipt_kind,"
                        + " physical_at) VALUES (?, ?, ?, ?, 1000, ?, ?)", batch, p.getId(), ordered, arrived, kind,
                at == null ? null : Timestamp.from(at));
    }

    private void supply(long batch, String phase, Product p, int ordered, int received, int replaced, int closed) {
        jdbc.update("INSERT INTO supplies (batch_id, title, phase, details) VALUES (?, 'IT', ?, '{}')", batch, phase);
        long supply = last("supplies");
        jdbc.update("INSERT INTO supply_documents (supply_id, file_manifest, readings, evidence, state)"
                + " VALUES (?, '{}', '{}', '{}', 'FIXED')", supply);
        jdbc.update("INSERT INTO supply_lines (supply_id, document_id, source_key, position_no, product_id, qty_ordered, qty_received,"
                        + " qty_replaced, qty_closed, match_state, facts, proof) VALUES (?, ?, 'a', 1, ?, ?, ?, ?, ?, 'CHOSEN', '{}', '{}')",
                supply, last("supply_documents"), p.getId(), ordered, received, replaced, closed);
    }

    private long last(String table) {
        return jdbc.queryForObject("SELECT MAX(id) FROM " + table, Long.class);
    }
}
