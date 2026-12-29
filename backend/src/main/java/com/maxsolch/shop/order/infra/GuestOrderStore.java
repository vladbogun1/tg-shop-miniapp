package com.maxsolch.shop.order.infra;

import com.maxsolch.shop.order.domain.OrderTransitions;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

/** The counters of guest orders in plain SQL: how many are open, and the ones that must not race (attempts, letters). */
@Repository
public class GuestOrderStore {

    private static final String OPEN_UNPAID = "select count(*) from order_guests g join orders o on o.id = g.order_id "
            + "where o.status in (" + OrderTransitions.OPEN_SQL + ") and o.paid = false and o.received_minor = 0 "
            + "and o.archived_at is null";

    private final JdbcTemplate jdbc;

    public GuestOrderStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Guest orders that hold goods without a payment. */
    public int openUnpaid() {
        return count(OPEN_UNPAID);
    }

    public int openUnpaidOfPhone(String phoneKey) {
        return count(OPEN_UNPAID + " and g.phone_key = ?", phoneKey);
    }

    public int createdFromIp(byte[] ipHash, Instant since) {
        return count("select count(*) from order_guests where ip_hash = ? and created_at >= ?",
                ipHash, Timestamp.from(since));
    }

    /**
     * Takes one attempt to answer the phone question: at most {@code max} since {@code windowStart}.
     *
     * @return false = no attempts left
     */
    public boolean takeAttempt(byte[] orderId, int max, Instant windowStart, Instant now) {
        Timestamp from = Timestamp.from(windowStart);
        // MySQL assigns from left to right: the counter is computed from the old start of the window.
        return jdbc.update("update order_guests set "
                        + "access_failures = if(access_failures_from is null or access_failures_from < ?, 1, access_failures + 1), "
                        + "access_failures_from = if(access_failures_from is null or access_failures_from < ?, ?, access_failures_from) "
                        + "where order_id = ? and (access_failures_from is null or access_failures_from < ? or access_failures < ?)",
                from, from, Timestamp.from(now), orderId, from, max) > 0;
    }

    public void forgetAttempts(byte[] orderId) {
        jdbc.update("update order_guests set access_failures = 0, access_failures_from = null where order_id = ?", orderId);
    }

    /** Takes the right to send the link again: at most once since {@code before}. */
    public boolean takeResend(byte[] orderId, Instant before, Instant now) {
        return jdbc.update("update order_guests set link_sent_at = ? where order_id = ? "
                + "and (link_sent_at is null or link_sent_at <= ?)", Timestamp.from(now), orderId, Timestamp.from(before)) > 0;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
