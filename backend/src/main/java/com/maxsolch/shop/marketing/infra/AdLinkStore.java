package com.maxsolch.shop.marketing.infra;

import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.domain.AdPlacement;
import com.maxsolch.shop.marketing.domain.AdTarget;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Table {@code ad_links}. */
@Repository
public class AdLinkStore {

    private static final String SELECT = "select id, code, name, placement, target_type, target_id, target_query, locale, "
            + "system_link, created_at, archived_at from ad_links ";

    private static final RowMapper<AdLink> ROW = (rs, i) -> new AdLink(rs.getLong("id"), rs.getString("code"),
            rs.getString("name"), AdPlacement.valueOf(rs.getString("placement")),
            AdTarget.valueOf(rs.getString("target_type")), rs.getBytes("target_id"), rs.getString("target_query"),
            rs.getString("locale"), rs.getBoolean("system_link"), rs.getTimestamp("created_at").toInstant(),
            SqlTime.instant(rs.getTimestamp("archived_at")));

    private final JdbcTemplate jdbc;

    public AdLinkStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Newest first; the unmarked-clicks link always last. */
    public List<AdLink> all() {
        return jdbc.query(SELECT + "order by system_link, id desc", ROW);
    }

    public Optional<AdLink> byCode(String code) {
        return jdbc.query(SELECT + "where code = ?", ROW, code).stream().findFirst();
    }

    public Optional<AdLink> byRequest(String requestId) {
        return jdbc.query(SELECT + "where request_id = ?", ROW, requestId).stream().findFirst();
    }

    /** False when the code or the request id is already taken. */
    public boolean insert(AdLink l, String requestId, Long adminId) {
        return jdbc.update("insert ignore into ad_links (code, name, placement, target_type, target_id, target_query, "
                        + "locale, request_id, created_by, created_at) values (?,?,?,?,?,?,?,?,?,?)",
                l.code(), l.name(), l.placement().name(), l.target().name(), l.targetId(), l.targetQuery(),
                l.locale(), requestId, adminId, Timestamp.from(l.createdAt())) > 0;
    }

    public void update(long id, String name, Instant archivedAt) {
        jdbc.update("update ad_links set name = ?, archived_at = ? where id = ?", name,
                SqlTime.timestamp(archivedAt), id);
    }
}
