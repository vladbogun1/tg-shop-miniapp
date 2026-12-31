package com.maxsolch.shop.marketing.infra;

import com.maxsolch.shop.marketing.domain.AdTouch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Table {@code ad_touches}: visits from ads and what became of them before an order. */
@Repository
public class AdTouchStore {

    /** Visits of one link in a period and how far they got. */
    public record ClickTotals(long linkId, int clicks, int signedIn, int checkouts) {
    }

    /** Visits of all links within one hour; {@code first} is the earliest of them. */
    public record HourClicks(Instant first, int clicks) {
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
        return spreadRefusal(userId, now, jdbc.update("update ad_touches set telegram_user_id = ?, bound_at = ? where id = ? "
                + "and telegram_user_id is null", userId, Timestamp.from(now), id) > 0);
    }

    public void startLogin(byte[] id, byte[] loginId) {
        jdbc.update("update ad_touches set login_id = ? where id = ? and telegram_user_id is null", loginId, id);
    }

    /** The visit whose sign-in was just confirmed in the bot. */
    public boolean bindByLogin(byte[] loginId, long userId, Instant now) {
        return spreadRefusal(userId, now, jdbc.update("update ad_touches set telegram_user_id = ?, bound_at = ? where login_id = ? "
                + "and telegram_user_id is null", userId, Timestamp.from(now), loginId) > 0);
    }

    /** The customer refused before, or the visit brought a refusal given as a guest: either holds for all their visits. */
    private boolean spreadRefusal(long userId, Instant now, boolean bound) {
        if (bound && (optedOut(userId) || jdbc.queryForObject("select count(*) from ad_touches where telegram_user_id = ? "
                + "and consent = ?", Integer.class, userId, AdTouch.DENIED) > 0)) {
            refuse(List.of(), userId, now);
        }
        return bound;
    }

    public boolean optedOut(long userId) {
        return jdbc.queryForObject("select count(*) from ad_opt_outs where telegram_user_id = ?", Integer.class, userId) > 0;
    }

    /** True on the first checkout of the visit. */
    public boolean checkout(byte[] id, Instant now) {
        return jdbc.update("update ad_touches set checkout_at = ? where id = ? and checkout_at is null",
                Timestamp.from(now), id) > 0;
    }

    /** These visits and everything of the customers they belong to; {@code userId}: who is signed in, may be null. */
    public void refuse(List<byte[]> ids, Long userId, Instant now) {
        Timestamp at = Timestamp.from(now);
        Set<Long> users = new HashSet<>();
        if (userId != null) {
            users.add(userId);
        }
        for (byte[] id : ids) {
            jdbc.update("update ad_touches set consent = ?, consent_at = ? where id = ?", AdTouch.DENIED, at, id);
            byId(id).map(AdTouch::telegramUserId).ifPresent(users::add);
        }
        for (Long user : users) {
            jdbc.update("insert ignore into ad_opt_outs (telegram_user_id, created_at) values (?, ?)", user, at);
            jdbc.update("update ad_touches set consent = ?, consent_at = ? where telegram_user_id = ?", AdTouch.DENIED, at, user);
        }
    }

    /** All visits of the signed-in customer and the guest ones among {@code ids}; nobody allows for another customer. */
    public void allow(List<byte[]> ids, Long userId, Instant now) {
        Timestamp at = Timestamp.from(now);
        for (byte[] id : ids) {
            jdbc.update("update ad_touches set consent = ?, consent_at = ? where id = ? and telegram_user_id is null",
                    AdTouch.GRANTED, at, id);
        }
        if (userId != null) {
            jdbc.update("delete from ad_opt_outs where telegram_user_id = ?", userId);
            jdbc.update("update ad_touches set consent = ?, consent_at = ? where telegram_user_id = ?", AdTouch.GRANTED, at, userId);
        }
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

    /** Hours, not days: which day an hour belongs to is decided in the shop's zone, not in the database's. */
    public List<HourClicks> hourly(Instant from, Instant to) {
        return jdbc.query("select min(clicked_at), count(*) from ad_touches where clicked_at >= ? and clicked_at < ? "
                        + "group by date_format(clicked_at, '%Y%m%d%H')",
                (rs, i) -> new HourClicks(rs.getTimestamp(1).toInstant(), rs.getInt(2)),
                Timestamp.from(from), Timestamp.from(to));
    }

    /** The click ids of TikTok are not needed after the sending window: counts stay, the id and its hash go. */
    public int forgetClickIds(Instant before) {
        return jdbc.update("update ad_touches set ttclid = null, ttclid_hash = null where clicked_at < ? "
                        + "and (ttclid is not null or ttclid_hash is not null)",
                Timestamp.from(before));
    }
}
