package com.maxsolch.shop.mail.infra;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.QueuedLetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Table {@code mail_outbox}: letters to send, each stored once. */
@Repository
public class MailOutboxStore {

    /**
     * @param waiting   not sent yet
     * @param failed    given up in the last 7 days
     * @param lastSent  when the mail server took a letter last, null = never
     * @param lastError of the newest letter that has not gone out
     */
    public record Health(long waiting, long failed, Instant lastSent, String lastError) {
    }

    /** Where the newest letter about something stands: PENDING, SENT, FAILED or CANCELLED. */
    public record State(String status, String error, Instant at) {
    }

    private static final int MAX_ERROR = 255;
    private static final int MAX_SUBJECT = 255;

    private final JdbcTemplate jdbc;

    public MailOutboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Not tried yet: such a letter can still be taken back. */
    private static final String UNTRIED = "status = 'PENDING' and attempts = 0";

    /**
     * @param sendAt not sent before this moment
     * @return false when a letter with this key is there already
     */
    public boolean add(String key, String kind, byte[] refId, Letter letter, Instant sendAt, Instant now) {
        return jdbc.update("insert ignore into mail_outbox (dedupe_key, kind, ref_id, recipient, subject, html, body_text, "
                        + "next_attempt_at, created_at) values (?,?,?,?,?,?,?,?,?)",
                key, kind, refId, letter.to(), cut(letter.subject(), MAX_SUBJECT), letter.html(), letter.text(),
                Timestamp.from(sendAt), Timestamp.from(now)) > 0;
    }

    /** The key of the newest letter of this kind about {@code refId} that has not been tried. */
    public Optional<String> untried(byte[] refId, String kind) {
        return jdbc.query("select dedupe_key from mail_outbox where ref_id = ? and kind = ? and " + UNTRIED
                + " order by id desc limit 1", (rs, i) -> rs.getString(1), refId, kind).stream().findFirst();
    }

    /** Moves an untried letter to another moment; false when there is none with this key. */
    public boolean hold(String key, Instant sendAt) {
        return jdbc.update("update mail_outbox set next_attempt_at = ? where dedupe_key = ? and " + UNTRIED,
                Timestamp.from(sendAt), key) == 1;
    }

    /**
     * Deletes an untried letter; false when there is none with this key. Not CANCELLED: the letters before it stay the
     * newest ones about their subject.
     */
    public boolean drop(String key) {
        return jdbc.update("delete from mail_outbox where dedupe_key = ? and " + UNTRIED, key) == 1;
    }

    public List<QueuedLetter> due(Instant now, int limit) {
        return jdbc.query("select id, kind, ref_id, recipient, subject, html, body_text, attempts from mail_outbox "
                        + "where status = 'PENDING' and next_attempt_at <= ? order by next_attempt_at, id limit ?",
                (rs, i) -> new QueuedLetter(rs.getLong(1), rs.getString(2), rs.getBytes(3),
                        new Letter(rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)), rs.getInt(8)),
                Timestamp.from(now), limit);
    }

    /**
     * Takes the letter for one attempt: it is not due again until {@code hold} passes, so a crash in the middle repeats
     * it later. False when somebody else took it, or it was cancelled or put off meanwhile.
     */
    public boolean claim(QueuedLetter l, Instant now, Duration hold) {
        return jdbc.update("update mail_outbox set attempts = attempts + 1, next_attempt_at = ? "
                        + "where id = ? and status = 'PENDING' and attempts = ? and next_attempt_at <= ?",
                Timestamp.from(now.plus(hold)), l.id(), l.attempts(), Timestamp.from(now)) == 1;
    }

    /** The body is wiped: it holds a personal link nobody needs here any more. */
    public void sent(long id, Instant now) {
        finish(id, "SENT", null, now);
    }

    public void failed(long id, String error, Instant now) {
        finish(id, "FAILED", error, now);
    }

    public void retry(long id, String error, Instant at) {
        jdbc.update("update mail_outbox set last_error = ?, next_attempt_at = ? where id = ? and status = 'PENDING'",
                cut(error, MAX_ERROR), Timestamp.from(at), id);
    }

    /** Letters about {@code refId} that have not gone out never will. */
    public int cancel(byte[] refId, Instant now) {
        return jdbc.update("update mail_outbox set status = 'CANCELLED', html = null, body_text = null, finished_at = ? "
                + "where ref_id = ? and status = 'PENDING'", Timestamp.from(now), refId);
    }

    /** A letter held for later does not count until its time comes. */
    public Optional<State> latest(byte[] refId, Instant now) {
        return jdbc.query("select status, last_error, coalesce(finished_at, created_at) from mail_outbox "
                        + "where ref_id = ? and not (" + UNTRIED + " and next_attempt_at > ?) order by id desc limit 1",
                (rs, i) -> new State(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()),
                refId, Timestamp.from(now.plusSeconds(1))) // the column keeps whole seconds, rounded up as well
                .stream().findFirst();
    }

    /** A letter given up, and no newer one about the same thing went out or is on its way. */
    public record Undelivered(long id, byte[] refId, String recipient, String error, Instant at) {
    }

    public List<Undelivered> undelivered(Instant since, int limit) {
        return jdbc.query("select m.id, m.ref_id, m.recipient, m.last_error, m.finished_at from mail_outbox m "
                        + "where m.status = 'FAILED' and m.ref_id is not null and m.finished_at > ? "
                        + "and not exists (select 1 from mail_outbox n where n.ref_id = m.ref_id and n.id > m.id) "
                        + "order by m.finished_at desc limit ?",
                (rs, i) -> new Undelivered(rs.getLong(1), rs.getBytes(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5).toInstant()),
                Timestamp.from(since), limit);
    }

    public Health health(Instant weekAgo) {
        String error = jdbc.query("select last_error from mail_outbox where last_error is not null "
                + "and status in ('PENDING', 'FAILED') order by id desc limit 1", (rs, i) -> rs.getString(1))
                .stream().findFirst().orElse(null);
        return jdbc.queryForObject("select coalesce(sum(status = 'PENDING'), 0), "
                        + "coalesce(sum(status = 'FAILED' and finished_at > ?), 0), "
                        + "max(case when status = 'SENT' then finished_at end) from mail_outbox",
                (rs, i) -> new Health(rs.getLong(1), rs.getLong(2),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(), error),
                Timestamp.from(weekAgo));
    }

    public int forget(Instant before) {
        return jdbc.update("delete from mail_outbox where created_at < ?", Timestamp.from(before));
    }

    private void finish(long id, String status, String error, Instant now) {
        jdbc.update("update mail_outbox set status = ?, last_error = ?, finished_at = ?, html = null, body_text = null "
                + "where id = ?", status, cut(error, MAX_ERROR), Timestamp.from(now), id);
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
