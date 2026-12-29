package com.maxsolch.shop.notification.infra;

import com.maxsolch.shop.notification.domain.Notice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Plain-SQL access to {@code notification_outbox} (V129). Every change of a row is one conditional statement. */
@Repository
public class OutboxStore {

    private static final int ERROR = 500;

    private final JdbcTemplate jdbc;

    public OutboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when this very message is already there */
    public boolean add(byte[] eventKey, String kind, long recipientId, String payload, Instant now, Instant due) {
        return jdbc.update("insert into notification_outbox (event_key, kind, recipient_id, payload, available_at, created_at) "
                        + "values (?, ?, ?, ?, ?, ?) on duplicate key update id = id",
                eventKey, kind, recipientId, payload, Timestamp.from(due), Timestamp.from(now)) == 1;
    }

    /** Takes unsent messages about {@code facts} (a part of their payload) out of the line; false when there was none, or it is on its way. */
    public boolean withdraw(String kind, long recipientId, String facts) {
        return jdbc.update("update notification_outbox set state = 'CANCELLED' where state = 'PENDING' and attempts = 0 "
                + "and kind = ? and recipient_id = ? and json_contains(payload, cast(? as json))", kind, recipientId, facts) > 0;
    }

    public List<Notice> due(Instant now, int limit) {
        return jdbc.query("select id, kind, recipient_id, payload, attempts from notification_outbox "
                        + "where state = 'PENDING' and available_at <= ? order by available_at, id limit ?",
                (rs, i) -> new Notice(rs.getLong("id"), rs.getString("kind"), rs.getLong("recipient_id"),
                        rs.getString("payload"), rs.getInt("attempts")),
                Timestamp.from(now), limit);
    }

    /** Takes the message for sending; false when another copy of the application was faster. */
    public boolean claim(long id, String by, Instant now) {
        return jdbc.update("update notification_outbox set state = 'SENDING', attempts = attempts + 1, claimed_at = ?, "
                + "claimed_by = ? where id = ? and state = 'PENDING'", Timestamp.from(now), by, id) == 1;
    }

    /** The end of a claimed message: SENT, FAILED, UNCERTAIN or CANCELLED. */
    public void finish(long id, String state, String error, Instant now) {
        jdbc.update("update notification_outbox set state = ?, last_error = ?, sent_at = ? where id = ? and state = 'SENDING'",
                state, cut(error), "SENT".equals(state) ? Timestamp.from(now) : null, id);
    }

    /** Surely not delivered: back in line, not before {@code at}. */
    public void later(long id, Instant at, String error) {
        jdbc.update("update notification_outbox set state = 'PENDING', available_at = ?, claimed_at = null, "
                + "claimed_by = null, last_error = ? where id = ? and state = 'SENDING'", Timestamp.from(at), cut(error), id);
    }

    /** Taken before {@code before} and never finished: the application died in the middle, nobody knows how it ended. */
    public int abandon(Instant before) {
        return jdbc.update("update notification_outbox set state = 'UNCERTAIN', last_error = 'interrupted while sending' "
                + "where state = 'SENDING' and claimed_at < ?", Timestamp.from(before));
    }

    public int deleteFinished(Instant before, int limit) {
        return jdbc.update("delete from notification_outbox where state not in ('PENDING', 'SENDING') and created_at < ? "
                + "limit ?", Timestamp.from(before), limit);
    }

    private static String cut(String s) {
        return s == null || s.length() <= ERROR ? s : s.substring(0, ERROR);
    }
}
