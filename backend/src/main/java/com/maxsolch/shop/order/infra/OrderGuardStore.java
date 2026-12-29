package com.maxsolch.shop.order.infra;

import com.maxsolch.shop.order.domain.OrderTransitions;
import com.maxsolch.shop.order.app.OrderGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Plain-SQL counters behind {@link OrderGuard} (served by {@code idx_orders_user_created}, V42). */
@Repository
public class OrderGuardStore {

    private final JdbcTemplate jdbc;

    public OrderGuardStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** NEW/APPROVED orders of the customer with no money received yet. */
    public int countUnpaid(long userId) {
        Integer n = jdbc.queryForObject("select count(*) from orders where user_id = ? "
                + "and status in (" + OrderTransitions.OPEN_SQL + ") and paid = false and received_minor = 0", Integer.class, userId);
        return n == null ? 0 : n;
    }

    /** Creation times of the customer's orders since {@code since}, oldest first. */
    public List<Instant> createdSince(long userId, Instant since) {
        return times("select created_at t from orders where user_id = ? and created_at >= ? order by created_at",
                userId, since);
    }

    /** When the customer cancelled their own orders since {@code since}, oldest first. */
    public List<Instant> selfCancelsSince(long userId, Instant since) {
        return times("select rejected_at t from orders where user_id = ? and cancelled_by_customer = true "
                + "and rejected_at >= ? order by rejected_at", userId, since);
    }

    /** Whether any order of these customers, of any age or status, has this number ({@code OrderGuest.phoneKey}). */
    public boolean orderedWithPhone(Collection<Long> userIds, String phoneKey) {
        if (userIds.isEmpty()) {
            return false;
        }
        List<Object> args = new ArrayList<>(userIds);
        args.add(phoneKey);
        // The phone is stored as typed: with spaces, brackets, +380 or 0.
        Boolean found = jdbc.queryForObject("select exists(select 1 from orders where user_id in ("
                + String.join(",", Collections.nCopies(userIds.size(), "?"))
                + ") and right(regexp_replace(phone, '[^0-9]', ''), 9) = ?)", Boolean.class, args.toArray());
        return Boolean.TRUE.equals(found);
    }

    private List<Instant> times(String sql, long userId, Instant since) {
        return jdbc.query(sql, (rs, i) -> {
            Timestamp t = rs.getTimestamp("t");
            return t == null ? null : t.toInstant();
        }, userId, Timestamp.from(since)).stream().filter(Objects::nonNull).toList();
    }
}
