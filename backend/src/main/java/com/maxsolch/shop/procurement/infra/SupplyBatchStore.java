package com.maxsolch.shop.procurement.infra;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * The batch of the accounting under a fixed supply. It has the number of the supply, so it is inserted with a given id, which JPA
 * does not do for this table; only when a batch made without a supply (by the version before) stands on the number, it gets
 * a free one. {@code supplies.batch_id} tells which. The goods of the supply come into it in hryvnias: the rate is already in the price of every line.
 */
@Repository
public class SupplyBatchStore {

    /**
     * @param id     of the batch; for a new one — the number wanted
     * @param status ORDERED, IN_TRANSIT or CUSTOMS
     */
    public record Head(long id, String title, Long supplierId, String status, boolean preorderOpen, int holdHours, String createdBy) {
    }

    private final JdbcTemplate jdbc;

    public SupplyBatchStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return the number the batch got */
    public long open(Head h, Instant now) {
        boolean taken = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM preorder_batches WHERE id = ?)", Boolean.class, h.id()));
        jdbc.update("""
                INSERT INTO preorder_batches (id, title, supplier_id, status, preorder_open, hold_hours, currency, fx_rate, cost_allocation, created_by,
                    in_transit_at)
                VALUES (?, ?, ?, ?, ?, ?, 'UAH', 1, 'MANUAL', ?, ?)""", taken ? null : h.id(), h.title(), h.supplierId(), h.status(), h.preorderOpen(), h.holdHours(),
                h.createdBy(), "ORDERED".equals(h.status()) ? null : Timestamp.from(now));
        return taken ? jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class) : h.id();
    }

    /** The supply was taken back to the check and is fixed again. */
    public void reopen(Head h) {
        int found = jdbc.update("""
                UPDATE preorder_batches SET title = ?, supplier_id = ?, status = ?, preorder_open = ?, cancelled_at = NULL, cancel_reason = NULL
                WHERE id = ? AND status = 'CANCELLED'""", h.title(), h.supplierId(), h.status(), h.preorderOpen(), h.id());
        if (found != 1) {
            throw new IllegalStateException("batch " + h.id() + " is not a cancelled one");
        }
    }

    public void cancel(long id, String reason, Instant now) {
        jdbc.update("UPDATE preorder_batches SET status = 'CANCELLED', preorder_open = FALSE, cancelled_at = ?, cancel_reason = ? WHERE id = ?",
                Timestamp.from(now), reason, id);
    }

    /** The cancelled order will come after all: nothing of it has been received, so its batch is open as before the first box. */
    public void restore(long id, String status, boolean preorderOpen) {
        int found = jdbc.update("""
                UPDATE preorder_batches SET status = ?, preorder_open = ?, arrived_at = NULL, cancelled_at = NULL, cancel_reason = NULL
                WHERE id = ? AND status = 'CANCELLED'""", status, preorderOpen, id);
        if (found != 1) {
            throw new IllegalStateException("batch " + id + " is not a cancelled one");
        }
    }

    public boolean paid(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM batch_expenses WHERE batch_id = ?)", Boolean.class, id));
    }

    /** Something already stands on the fixed order: a box (even a cancelled one), goods, an expense somebody entered or proved with a file, or it was received by the old screen. */
    public boolean used(long supplyId, long batchId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM supply_boxes WHERE supply_id = ?) OR EXISTS (SELECT 1 FROM preorder_batch_items WHERE batch_id = ?)
                    OR EXISTS (SELECT 1 FROM batch_expenses e WHERE e.batch_id = ?
                        AND (e.supply_source_key IS NULL OR EXISTS (SELECT 1 FROM batch_expense_files f WHERE f.expense_id = e.id)))
                    OR EXISTS (SELECT 1 FROM preorder_batches WHERE id = ? AND status IN ('ARRIVED', 'CANCELLED'))""",
                Boolean.class, supplyId, batchId, batchId, batchId));
    }
}
