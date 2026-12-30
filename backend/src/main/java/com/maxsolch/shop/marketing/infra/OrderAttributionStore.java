package com.maxsolch.shop.marketing.infra;

import com.maxsolch.shop.marketing.domain.OrderAttribution;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Table {@code order_attribution}: which ad an order came from. */
@Repository
public class OrderAttributionStore {

    private static final String SELECT = "select order_id, link_id, touch_id, clicked_at, ordered_at, inherited_from "
            + "from order_attribution ";

    private static final RowMapper<OrderAttribution> ROW = (rs, i) -> new OrderAttribution(rs.getBytes("order_id"),
            rs.getLong("link_id"), rs.getBytes("touch_id"), rs.getTimestamp("clicked_at").toInstant(),
            rs.getTimestamp("ordered_at").toInstant(), rs.getBytes("inherited_from"));

    private final JdbcTemplate jdbc;

    public OrderAttributionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OrderAttribution> of(byte[] orderId) {
        return jdbc.query(SELECT + "where order_id = ?", ROW, orderId).stream().findFirst();
    }

    /** Marks the order unless it is marked already. */
    public void insert(OrderAttribution a) {
        jdbc.update("insert ignore into order_attribution (order_id, link_id, touch_id, clicked_at, ordered_at, "
                        + "inherited_from) values (?,?,?,?,?,?)",
                a.orderId(), a.linkId(), a.touchId(), Timestamp.from(a.clickedAt()), Timestamp.from(a.orderedAt()),
                a.inheritedFrom());
    }

    public List<byte[]> orderedSince(Instant since) {
        return jdbc.query("select order_id from order_attribution where ordered_at >= ?", (rs, i) -> rs.getBytes(1),
                Timestamp.from(since));
    }

    public List<OrderAttribution> ofOrders(Collection<byte[]> orderIds) {
        if (orderIds.isEmpty()) {
            return List.of();
        }
        String marks = String.join(",", Collections.nCopies(orderIds.size(), "?"));
        return jdbc.query(SELECT + "where order_id in (" + marks + ")", ROW, orderIds.toArray());
    }

    /** Orders by the date of the CLICK: a late payment still belongs to the day the ad worked. */
    public List<OrderAttribution> clickedIn(Instant from, Instant to) {
        return jdbc.query(SELECT + "where clicked_at >= ? and clicked_at < ? order by ordered_at desc", ROW,
                Timestamp.from(from), Timestamp.from(to));
    }
}
