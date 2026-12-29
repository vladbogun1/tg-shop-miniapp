package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.SupplyGroup;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Which supplies the list shows, the newest first. */
@Repository
public class SupplyListStore {

    private static final String ALIVE = "(s.deleted_at IS NULL AND s.phase NOT IN ('CANCELLED', 'MERGED'))";

    /**
     * @param text    of the title, an order number or the words of the supplier
     * @param number  the text is the number of a supply; null — it is not
     * @param cards   the products of the shop with that text in the name
     * @param waiting the supplies of the group {@code WAITING}
     * @param before  the last id already shown
     */
    public record Filter(SupplyGroup group, Collection<Long> waiting, String text, Long number, List<UUID> cards, Long supplierId, long before,
                         int limit) {
    }

    public record Counts(int all, int onTheWay, int received, int off) {
    }

    private final JdbcTemplate jdbc;

    public SupplyListStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Counts counts() {
        return jdbc.queryForObject("SELECT COALESCE(SUM(" + ALIVE + "), 0), COALESCE(SUM(" + in(SupplyGroup.ON_THE_WAY) + "), 0), COALESCE(SUM("
                        + in(SupplyGroup.RECEIVED) + "), 0), COUNT(*) FROM supplies s",
                (rs, i) -> new Counts(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4) - rs.getInt(1)));
    }

    public List<Long> find(Filter f) {
        if (f.group() == SupplyGroup.WAITING && f.waiting().isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder("SELECT s.id FROM supplies s WHERE s.id < ? AND ").append(in(f.group()));
        List<Object> args = new ArrayList<>(List.of(f.before()));
        if (f.group() == SupplyGroup.WAITING) {
            sql.append(" AND s.id IN (").append(marks(f.waiting())).append(')');
            args.addAll(f.waiting());
        }
        if (f.supplierId() != null) {
            sql.append(" AND (s.supplier_id = ? OR EXISTS (SELECT 1 FROM supply_documents d WHERE d.supply_id = s.id AND d.supplier_id = ?))");
            args.add(f.supplierId());
            args.add(f.supplierId());
        }
        if (f.text() != null) {
            text(f, sql, args);
        }
        args.add(f.limit());
        return jdbc.queryForList(sql.append(" ORDER BY s.id DESC LIMIT ?").toString(), Long.class, args.toArray());
    }

    private static void text(Filter f, StringBuilder sql, List<Object> args) {
        String like = "%" + f.text().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        sql.append("""
                 AND (s.id = ? OR s.title LIKE ? OR EXISTS (SELECT 1 FROM suppliers p WHERE p.id = s.supplier_id AND p.name LIKE ?)
                OR EXISTS (SELECT 1 FROM supply_documents d WHERE d.supply_id = s.id AND d.order_no LIKE ?)
                OR EXISTS (SELECT 1 FROM supply_lines l WHERE l.supply_id = s.id
                AND (l.title_original LIKE ? OR l.title_ru LIKE ?""");
        args.add(f.number() == null ? -1L : f.number());
        args.addAll(List.of(like, like, like, like, like));
        if (!f.cards().isEmpty()) {
            sql.append(" OR l.product_id IN (").append(marks(f.cards())).append(')');
            f.cards().forEach(c -> args.add(UuidUtil.toBytes(c)));
        }
        sql.append(")))");
    }

    private static String in(SupplyGroup g) {
        return switch (g) {
            case ALL, WAITING -> ALIVE;
            case ON_THE_WAY -> "(s.deleted_at IS NULL AND s.phase IN ('FIXED', 'PARTIAL'))";
            case RECEIVED -> "(s.deleted_at IS NULL AND s.phase = 'RECEIVED')";
            case OFF -> "NOT " + ALIVE;
        };
    }

    private static String marks(Collection<?> values) {
        return values.stream().map(v -> "?").collect(Collectors.joining(","));
    }
}
