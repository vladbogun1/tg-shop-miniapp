package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.evidence.MemoryRule.Chosen;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/** What is known about the words of the suppliers: the events that carry a memory key and the lines that have the same one. */
@Repository
public class SupplyMemoryStore {

    public static final String OBSERVED = "MEMORY_OBSERVED";
    public static final String REVOKED = "MEMORY_REVOKED";

    /** «Это не тот товар», and goods that came as something else. */
    private static final String TAKEN_BACK = " IN ('" + REVOKED + "', 'CORRECTION')";

    /** @param data of an observation */
    public record Mark(byte[] key, String data) {
    }

    /** @param key of the words the card was chosen for */
    public record ChosenFor(byte[] key, Chosen card) {
    }

    /** @param id of the supply */
    public record Linked(long id, String title, String phase) {
    }

    private static final String LAST = "(SELECT MAX(r.id) FROM supply_events r WHERE r.memory_key = e.memory_key AND r.event_type" + TAKEN_BACK + ")";

    /** What was taken back, with its box or by itself, proves nothing. */
    private static final String STANDS = " AND NOT EXISTS (SELECT 1 FROM supply_boxes b WHERE b.id = e.box_id AND NOT EXISTS ("
            + "SELECT 1 FROM preorder_batch_items i WHERE i.supply_box_id = b.id AND i.supply_line_id = e.line_id))";

    private final JdbcTemplate jdbc;

    public SupplyMemoryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Observations nobody has revoked since. */
    public List<Mark> observed() {
        return jdbc.query("SELECT e.memory_key, e.after_data FROM supply_events e WHERE e.memory_key IS NOT NULL AND e.event_type = '" + OBSERVED
                + "' AND e.id > COALESCE(" + LAST + ", 0)" + STANDS + " ORDER BY e.id", (rs, i) -> new Mark(rs.getBytes(1), rs.getString(2)));
    }

    /** What people chose for words that were observed, after the last revocation of them. */
    public List<ChosenFor> chosen() {
        return jdbc.query("""
                        SELECT DISTINCT l.memory_key, l.product_id, l.variant_id
                        FROM supply_lines l JOIN supplies s ON s.id = l.supply_id
                        WHERE l.memory_key IN (SELECT memory_key FROM supply_events WHERE event_type = 'MEMORY_OBSERVED')
                          AND l.match_state = 'CHOSEN' AND l.line_state = 'ACTIVE' AND s.deleted_at IS NULL AND s.phase NOT IN ('CANCELLED', 'MERGED')
                          AND l.created_at > COALESCE((SELECT MAX(r.created_at) FROM supply_events r
                                                       WHERE r.memory_key = l.memory_key AND r.event_type IN ('MEMORY_REVOKED', 'CORRECTION')), '1970-01-02')""",
                (rs, i) -> new ChosenFor(rs.getBytes(1), new Chosen(UuidUtil.toUuid(rs.getBytes(2)), UuidUtil.toUuid(rs.getBytes(3)))));
    }

    /** @param title the former section kept the name and the variant in one string, then {@code variant} is null */
    public record Before(String title, String variant, Chosen card) {
    }

    /** What these words of any supplier were last taken for, the former section included. A hint for a person: some of it was a mistake. */
    public List<Before> before() {
        return jdbc.query("""
                SELECT source_key, NULL, product_id, variant_id, updated_at AS at FROM supplier_aliases
                UNION ALL
                SELECT l.title_original, COALESCE(l.variant_original, ''), l.product_id, l.variant_id, l.created_at FROM supply_lines l JOIN supplies s ON s.id = l.supply_id
                WHERE l.match_state = 'CHOSEN' AND l.line_state = 'ACTIVE' AND l.product_id IS NOT NULL AND l.title_original IS NOT NULL
                  AND s.deleted_at IS NULL AND s.phase NOT IN ('CANCELLED', 'MERGED')
                ORDER BY at DESC LIMIT 3000""", (rs, i) -> new Before(rs.getString(1), rs.getString(2), new Chosen(UuidUtil.toUuid(rs.getBytes(3)), UuidUtil.toUuid(rs.getBytes(4)))));
    }

    /** There is something to revoke. */
    public boolean known(byte[] key) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM supply_events e WHERE e.memory_key = ? AND e.event_type = '" + OBSERVED
                + "' AND e.id > COALESCE(" + LAST + ", 0)" + STANDS + ")", Boolean.class, (Object) key));
    }

    /** The live supplies that have a line with these words. */
    public List<Linked> linked(byte[] key) {
        return jdbc.query("""
                SELECT DISTINCT s.id, s.title, s.phase FROM supply_lines l JOIN supplies s ON s.id = l.supply_id
                WHERE l.memory_key = ? AND l.line_state <> 'SKIPPED' AND s.deleted_at IS NULL AND s.phase NOT IN ('CANCELLED', 'MERGED')
                ORDER BY s.id DESC LIMIT 100""", (rs, i) -> new Linked(rs.getLong(1), rs.getString(2), rs.getString(3)), (Object) key);
    }
}
