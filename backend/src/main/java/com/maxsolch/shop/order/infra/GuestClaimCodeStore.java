package com.maxsolch.shop.order.infra;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** The codes that prove a customer reads the mailbox of a guest order. Only the newest code of a customer counts. */
@Repository
public class GuestClaimCodeStore {

    public record Code(long id, String email, byte[] hash, Instant expiresAt, boolean confirmed) {
    }

    private final JdbcTemplate jdbc;

    public GuestClaimCodeStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(long userId, String email, byte[] hash, Instant now, Instant expiresAt) {
        jdbc.update("insert into guest_claim_codes (user_id, email, code_hash, created_at, expires_at) "
                + "values (?, ?, ?, ?, ?)", userId, email, hash, Timestamp.from(now), Timestamp.from(expiresAt));
    }

    public Optional<Code> newest(long userId) {
        return jdbc.query("select id, email, code_hash, expires_at, confirmed_at from guest_claim_codes "
                        + "where user_id = ? order by id desc limit 1",
                (rs, i) -> new Code(rs.getLong(1), rs.getString(2), rs.getBytes(3), rs.getTimestamp(4).toInstant(),
                        rs.getTimestamp(5) != null), userId).stream().findFirst();
    }

    public int sentToUser(long userId, Instant since) {
        return count("select count(*) from guest_claim_codes where user_id = ? and created_at > ?", userId, since);
    }

    public int sentToEmail(String email, Instant since) {
        return count("select count(*) from guest_claim_codes where email = ? and created_at > ?", email, since);
    }

    /** Takes one attempt to type the code: a statement of its own, so a refusal afterwards does not give it back. */
    public boolean takeAttempt(long id, int max) {
        return jdbc.update("update guest_claim_codes set attempts = attempts + 1 where id = ? and attempts < ?",
                id, max) > 0;
    }

    /** The code was right: {@code until} is how long the orders of the mailbox may be added. */
    public void confirm(long id, Instant now, Instant until) {
        jdbc.update("update guest_claim_codes set confirmed_at = ?, expires_at = ? where id = ?",
                Timestamp.from(now), Timestamp.from(until), id);
    }

    public void deleteOlderThan(Instant before) {
        jdbc.update("delete from guest_claim_codes where created_at < ?", Timestamp.from(before));
    }

    private int count(String sql, Object who, Instant since) {
        Integer n = jdbc.queryForObject(sql, Integer.class, who, Timestamp.from(since));
        return n == null ? 0 : n;
    }
}
