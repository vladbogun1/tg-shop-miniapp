package com.maxsolch.shop.marketing.infra;

import com.maxsolch.shop.marketing.domain.AdTouch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Table {@code ad_touches}: visits from ads and what became of them before an order. */
@Repository
public class AdTouchStore {

    /** Visits of one link in a period and how far they got. */
    public record ClickTotals(long linkId, int clicks, int signedIn, int checkouts) {
    }

    private static final String SELECT = "select id, link_id, surface, ttclid, landing_path, telegram_user_id, clicked_at, "
            + "consent from ad_touches ";

    private static final RowMapper<AdTouch> ROW = (rs, i) -> {
        long user = rs.getLong("telegram_user_id");
        Long userId = rs.wasNull() ? null : user;
        return new AdTouch(rs.getBytes("id"), rs.getLong("link_id"), rs.getString("surface"), rs.getString("ttclid"),
                rs.getString("landing_path"), userId, rs.getTimestamp("clicked_at").toInstant(), rs.getString("consent"));
    };

    private final JdbcTemplate jdbc;

    public AdTouchStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AdTouch> byId(byte[] id) {
        return jdbc.query(SELECT + "where id = ?", ROW, id).stream().findFirst();
    }

    public Optional<AdTouch> byClick(String ttclidHash) {
        return jdbc.query(SELECT + "where ttclid_hash = ?", ROW, ttclidHash).stream().findFirst();
    }

    /** The same, stored by another request a moment ago: a plain read of this transaction would not see it. */
    public Optional<AdTouch> byClickJustStored(String ttclidHash) {
        return jdbc.query(SELECT + "where ttclid_hash = ? for share", ROW, ttclidHash).stream().findFirst();
    }

    /** False when this TikTok click is already stored (two tabs, a double request). */
    public boolean insert(AdTouch t, String ttclidHash) {
        return jdbc.update("insert ignore into ad_touches (id, link_id, surface, ttclid_hash, ttclid, landing_path, "
                        + "clicked_at) values (?,?,?,?,?,?,?)",
                t.id(), t.linkId(), t.surface(), ttclidHash, t.ttclid(), t.landingPath(),
                Timestamp.from(t.clickedAt())) > 0;
    }

    /** Remembers whose visit it is; a visit already bound keeps its person (two accounts on one phone). */
    public boolean bind(byte[] id, long userId, Instant now) {
        return spreadRefusal(userId, jdbc.update("update ad_touches set telegram_user_id = ?, bound_at = ? where id = ? "
                + "and telegram_user_id is null", userId, Timestamp.from(now), id) > 0);
    }

    public void startLogin(byte[] id, byte[] loginId) {
        jdbc.update("update ad_touches set login_id = ? where id = ? and telegram_user_id is null", loginId, id);
    }

    /** The visit whose sign-in was just confirmed in the bot. */
    public boolean bindByLogin(byte[] loginId, long userId, Instant now) {
        return spreadRefusal(userId, jdbc.update("update ad_touches set telegram_user_id = ?, bound_at = ? where login_id = ? "
                + "and telegram_user_id is null", userId, Timestamp.from(now), loginId) > 0);
    }

    /** A refusal given on one device or before the sign-in holds for all visits of the customer without an own answer. */
    private boolean spreadRefusal(long userId, boolean bound) {
        if (bound) {
            jdbc.update("update ad_touches t join (select consent, consent_at from ad_touches where telegram_user_id = ? "
                    + "and consent is not null order by consent_at desc, consent limit 1) answer "
                    + "set t.consent = answer.consent, t.consent_at = answer.consent_at "
                    + "where t.telegram_user_id = ? and t.consent is null and answer.consent = ?", userId, userId, AdTouch.DENIED);
        }
        return bound;
    }

    /** True on the first checkout of the visit. */
    public boolean checkout(byte[] id, Instant now) {
        return jdbc.update("update ad_touches set checkout_at = ? where id = ? and checkout_at is null",
                Timestamp.from(now), id) > 0;
    }

    public void grant(byte[] id, Instant now) {
        jdbc.update("update ad_touches set consent = ?, consent_at = ? where id = ?", AdTouch.GRANTED, Timestamp.from(now), id);
    }

    /** This visit and all the others of the same customer. */
    public void deny(byte[] id, Instant now) {
        jdbc.update("update ad_touches t join ad_touches me on me.id = ? set t.consent = ?, t.consent_at = ? "
                + "where t.id = me.id or t.telegram_user_id = me.telegram_user_id", id, AdTouch.DENIED, Timestamp.from(now));
    }

    /** The last ad visit of this customer in {@code [from, to]}. */
    public Optional<AdTouch> lastOf(long userId, Instant from, Instant to) {
        return jdbc.query(SELECT + "where telegram_user_id = ? and clicked_at between ? and ? "
                        + "order by clicked_at desc, id desc limit 1",
                ROW, userId, Timestamp.from(from), Timestamp.from(to)).stream().findFirst();
    }

    /** Customers with an ad visit since then: whose orders the reconciliation looks at. */
    public List<Long> usersSince(Instant since) {
        return jdbc.queryForList("select distinct telegram_user_id from ad_touches where telegram_user_id is not null "
                + "and clicked_at >= ?", Long.class, Timestamp.from(since));
    }

    public Map<Long, ClickTotals> funnels(Instant from, Instant to) {
        return jdbc.query("select link_id, count(*) c, count(telegram_user_id) s, count(checkout_at) k from ad_touches "
                                + "where clicked_at >= ? and clicked_at < ? group by link_id",
                        (rs, i) -> new ClickTotals(rs.getLong(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                        Timestamp.from(from), Timestamp.from(to))
                .stream().collect(Collectors.toMap(ClickTotals::linkId, Function.identity()));
    }

    /** The click ids of TikTok are not needed after the sending window: counts stay, the id and its hash go. */
    public int forgetClickIds(Instant before) {
        return jdbc.update("update ad_touches set ttclid = null, ttclid_hash = null where clicked_at < ? "
                        + "and (ttclid is not null or ttclid_hash is not null)",
                Timestamp.from(before));
    }
}
