package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What the review of a supply asks about the other ones: earlier prices and the same order number. */
@Repository
public class SupplyLookups {

    /** The price of one in kopecks after the discounts, without the delivery. */
    public record Bought(UUID productId, UUID variantId, long unitMinor, LocalDate on) {
    }

    private final JdbcTemplate jdbc;

    public SupplyLookups(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Fixed purchases of other supplies: one line is one observation, however many units it had. */
    public List<Bought> bought(long exceptSupply) {
        return jdbc.query("""
                        SELECT l.product_id, l.variant_id, ROUND(l.net_uah_minor / l.qty_ordered) AS unit, DATE(COALESCE(d.ordered_on, s.created_at)) AS on_day
                        FROM supply_lines l
                                 JOIN supplies s ON s.id = l.supply_id
                                 JOIN supply_documents d ON d.id = l.document_id
                        WHERE l.supply_id <> ? AND s.phase IN ('FIXED', 'PARTIAL', 'RECEIVED') AND s.deleted_at IS NULL
                          AND l.line_state = 'ACTIVE' AND l.product_id IS NOT NULL AND l.qty_ordered > 0 AND l.net_uah_minor > 0""",
                (rs, i) -> new Bought(UuidUtil.toUuid(rs.getBytes(1)), UuidUtil.toUuid(rs.getBytes(2)), rs.getLong(3), rs.getObject(4, LocalDate.class)),
                exceptSupply);
    }

    /**
     * Another live supply with this order number. The supplier is not compared: two sellers rarely share a number, and a seller
     * nobody has chosen yet must not hide a repeat.
     *
     * @param bare the number without its punctuation, upper case; null — too short to compare by itself
     * @param key  of the supplier and the number together; null — no supplier yet
     */
    public Optional<Long> sameOrder(String bare, byte[] key, long exceptSupply) {
        return jdbc.query("""
                SELECT d.supply_id FROM supply_documents d JOIN supplies s ON s.id = d.supply_id
                WHERE d.supply_id <> ? AND d.order_no IS NOT NULL AND d.state <> 'EXCLUDED' AND s.deleted_at IS NULL
                  AND s.phase NOT IN ('CANCELLED', 'MERGED')
                  AND (d.order_key = ? OR REGEXP_REPLACE(UPPER(d.order_no), '[^0-9A-Z]', '') = ?)
                ORDER BY d.supply_id LIMIT 1""", (rs, i) -> rs.getLong(1), exceptSupply, key, bare).stream().findFirst();
    }

    /** A live supply, other than this one, that has any of these stored pictures. */
    public boolean pictureUsed(List<Long> fileIds) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM supply_documents d JOIN supplies s ON s.id = d.supply_id
                WHERE s.deleted_at IS NULL AND JSON_OVERLAPS(JSON_EXTRACT(d.file_manifest, '$.pages[*].fileId'), CAST(? AS JSON)))""",
                Boolean.class, fileIds.toString()));
    }

    /** The supply an old address leads to: of a draft or of a batch of the former screens. */
    public Optional<Long> byLegacy(Long draftId, Long batchId) {
        return jdbc.query("SELECT id FROM supplies WHERE (? IS NOT NULL AND legacy_draft_id = ?) OR (? IS NOT NULL AND batch_id = ?) "
                + "UNION SELECT supply_id FROM supply_documents WHERE ? IS NOT NULL AND legacy_draft_id = ? LIMIT 1",
                (rs, i) -> rs.getLong(1), draftId, draftId, batchId, batchId, draftId, draftId).stream().findFirst();
    }
}
