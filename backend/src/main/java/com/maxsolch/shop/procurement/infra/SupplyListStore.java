package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.platform.util.UuidUtil;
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

    /**
     * @param text   of the title, an order number or the words of the supplier
     * @param cards  the products of the shop with that text in the name
     * @param phases empty — any
     * @param before the last id already shown
     */
    public record Filter(String text, List<UUID> cards, Collection<String> phases, Long supplierId, boolean deleted, long before, int limit) {
    }

    private final JdbcTemplate jdbc;

    public SupplyListStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Long> find(Filter f) {
        StringBuilder sql = new StringBuilder("SELECT s.id FROM supplies s WHERE s.id < ? AND s.deleted_at IS ").append(f.deleted() ? "NOT NULL" : "NULL");
        List<Object> args = new ArrayList<>(List.of(f.before()));
        if (!f.phases().isEmpty()) {
            sql.append(" AND s.phase IN (").append(f.phases().stream().map(p -> "?").collect(Collectors.joining(","))).append(')');
            args.addAll(f.phases());
        }
        if (f.supplierId() != null) {
            sql.append(" AND (s.supplier_id = ? OR EXISTS (SELECT 1 FROM supply_documents d WHERE d.supply_id = s.id AND d.supplier_id = ?))");
            args.add(f.supplierId());
            args.add(f.supplierId());
        }
        if (f.text() != null) {
            String like = "%" + f.text().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            sql.append("""
                     AND (s.title LIKE ? OR EXISTS (SELECT 1 FROM supply_documents d WHERE d.supply_id = s.id AND d.order_no LIKE ?)
                    OR EXISTS (SELECT 1 FROM supply_lines l WHERE l.supply_id = s.id
                    AND (l.title_original LIKE ? OR l.title_ru LIKE ?""");
            args.addAll(List.of(like, like, like, like));
            if (!f.cards().isEmpty()) {
                sql.append(" OR l.product_id IN (").append(f.cards().stream().map(c -> "?").collect(Collectors.joining(","))).append(')');
                f.cards().forEach(c -> args.add(UuidUtil.toBytes(c)));
            }
            sql.append(")))");
        }
        args.add(f.limit());
        return jdbc.queryForList(sql.append(" ORDER BY s.id DESC LIMIT ?").toString(), Long.class, args.toArray());
    }
}
