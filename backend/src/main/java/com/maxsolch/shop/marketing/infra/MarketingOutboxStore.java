package com.maxsolch.shop.marketing.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.marketing.domain.AdEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Table {@code marketing_outbox}: events for the ad network, each stored once. */
@Repository
public class MarketingOutboxStore {

    /** {@code waiting}: not sent yet; {@code failed}: given up in the last 7 days. */
    public record Health(long waiting, long failed) {
    }

    private static final int MAX_ERROR = 255;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public MarketingOutboxStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Does nothing when the event with this key is already there. */
    public void add(String key, AdEvent.Type type, byte[] touchId, AdEvent.Payload payload, Instant occurredAt, Instant now) {
        jdbc.update("insert ignore into marketing_outbox (dedupe_key, event, touch_id, payload, next_attempt_at, "
                        + "occurred_at) values (?,?,?,?,?,?)",
                key, type.name(), touchId, write(payload), Timestamp.from(now), Timestamp.from(occurredAt));
    }

    /** How many events this visit has made: the public endpoint must not fill the queue. */
    public int countOf(byte[] touchId) {
        return jdbc.queryForObject("select count(*) from marketing_outbox where touch_id = ?", Integer.class, touchId);
    }

    /** Purchases go first: they matter most and must not wait behind a wave of views. */
    public List<AdEvent> due(Instant now, int limit) {
        return jdbc.query("select id, dedupe_key, event, touch_id, payload, attempts, occurred_at from marketing_outbox "
                        + "where status = 'PENDING' and next_attempt_at <= ? order by event = 'PURCHASE' desc, next_attempt_at limit ?",
                (rs, i) -> new AdEvent(rs.getLong(1), rs.getString(2), AdEvent.Type.valueOf(rs.getString(3)),
                        rs.getBytes(4), read(rs.getString(5)), rs.getInt(6), rs.getTimestamp(7).toInstant()),
                Timestamp.from(now), limit);
    }

    public void sent(long id, Instant now) {
        finish(id, "SENT", null, now);
    }

    /** Not to be sent any more: too old, or the visitor took the consent back. */
    public void skipped(long id, String why, Instant now) {
        finish(id, "SKIPPED", why, now);
    }

    public void dead(long id, String error, Instant now) {
        finish(id, "DEAD", error, now);
    }

    public void retry(long id, String error, Instant at) {
        jdbc.update("update marketing_outbox set attempts = attempts + 1, last_error = ?, next_attempt_at = ? where id = ?",
                cut(error), Timestamp.from(at), id);
    }

    public Health health() {
        return jdbc.queryForObject("select coalesce(sum(status = 'PENDING'), 0), "
                        + "coalesce(sum(status = 'DEAD' and finished_at > now() - interval 7 day), 0) from marketing_outbox",
                (rs, i) -> new Health(rs.getLong(1), rs.getLong(2)));
    }

    /** Also those left waiting when the sending was switched off. */
    public int forget(Instant before) {
        return jdbc.update("delete from marketing_outbox where occurred_at < ?",
                Timestamp.from(before));
    }

    private void finish(long id, String status, String error, Instant now) {
        jdbc.update("update marketing_outbox set status = ?, attempts = attempts + 1, last_error = ?, finished_at = ? "
                + "where id = ?", status, cut(error), Timestamp.from(now), id);
    }

    private static String cut(String s) {
        return s == null || s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
    }

    private String write(AdEvent.Payload payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private AdEvent.Payload read(String raw) {
        try {
            return json.readValue(raw, AdEvent.Payload.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
