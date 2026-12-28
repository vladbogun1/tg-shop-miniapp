package com.maxsolch.shop.whatsnew.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.whatsnew.domain.ReleaseNote;
import com.maxsolch.shop.whatsnew.domain.ReleaseNoteContent;
import com.maxsolch.shop.whatsnew.domain.ReleaseVersion;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Tables {@code release_notes} and {@code release_note_seen}. {@code upTo} in the reads is the running version: a note
 * of a newer one stays out of sight (after a rollback the shop does not have what it tells about).
 */
@Repository
public class ReleaseNoteStore {

    private static final String COLUMNS = "select id, version, released_on, content from release_notes ";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ReleaseNoteStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Adds the note or replaces the text of the same version; the id stays, so a correction is not news again. */
    public void put(ReleaseVersion version, LocalDate releasedOn, ReleaseNoteContent content, Instant now) {
        jdbc.update("insert into release_notes (version, version_order, released_on, content, published_at, updated_at) "
                        + "values (?,?,?,?,?,?) as n on duplicate key update released_on = n.released_on, "
                        + "content = n.content, updated_at = n.updated_at",
                version.toString(), version.order(), Date.valueOf(releasedOn), write(content), Timestamp.from(now),
                Timestamp.from(now));
    }

    /** Newest version first, {@code upTo} included. */
    public List<ReleaseNote> page(long upTo, int limit) {
        return jdbc.query(COLUMNS + "where version_order <= ? order by version_order desc limit ?", row(), upTo, limit);
    }

    /** The note published last. */
    public Optional<ReleaseNote> latest(long upTo) {
        return jdbc.query(COLUMNS + "where version_order <= ? order by id desc limit 1", row(), upTo).stream().findFirst();
    }

    public int countAfter(long noteId, long upTo) {
        Integer n = jdbc.queryForObject("select count(*) from release_notes where id > ? and version_order <= ?",
                Integer.class, noteId, upTo);
        return n == null ? 0 : n;
    }

    public Optional<Long> lastSeen(long adminId) {
        return jdbc.queryForList("select last_note_id from release_note_seen where admin_id = ?", Long.class, adminId)
                .stream().findFirst();
    }

    /** Never moves back: two open windows may report in any order. */
    public void markSeen(long adminId, long noteId, Instant now) {
        jdbc.update("insert into release_note_seen (admin_id, last_note_id, seen_at) values (?,?,?) as n "
                        + "on duplicate key update last_note_id = greatest(release_note_seen.last_note_id, n.last_note_id), "
                        + "seen_at = n.seen_at",
                adminId, noteId, Timestamp.from(now));
    }

    private RowMapper<ReleaseNote> row() {
        return (rs, i) -> new ReleaseNote(rs.getLong(1), rs.getString(2), rs.getDate(3).toLocalDate(), read(rs.getString(4)));
    }

    private String write(ReleaseNoteContent content) {
        try {
            return json.writeValueAsString(content);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("release note is not writable as JSON", e);
        }
    }

    private ReleaseNoteContent read(String raw) {
        try {
            return json.readValue(raw, ReleaseNoteContent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("release note in the database is not readable", e);
        }
    }
}
