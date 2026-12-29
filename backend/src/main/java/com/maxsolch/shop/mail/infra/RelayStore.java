package com.maxsolch.shop.mail.infra;

import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** Table {@code mail_resend}: the senders entered in the admin panel, one row per {@link Relay}. The key is encrypted. */
@Repository
public class RelayStore {

    /** @param problem why the last letter was not taken, null = it was */
    public record Row(String address, String sealedKey, RelaySender.Problem problem, String problemText, Instant problemAt) {
    }

    private static final int MAX_TEXT = 255;

    private final JdbcTemplate jdbc;

    public RelayStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Row> find(Relay relay) {
        return jdbc.query("select address, key_enc, problem, problem_text, problem_at from mail_resend where id = ?",
                (rs, i) -> new Row(rs.getString(1), rs.getString(2),
                        rs.getString(3) == null ? null : RelaySender.Problem.valueOf(rs.getString(3)), rs.getString(4),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()), relay.row()).stream().findFirst();
    }

    public void save(Relay relay, String address, String sealedKey, long adminId, Instant now) {
        jdbc.update("insert into mail_resend (id, address, key_enc, updated_at, updated_by) values (?,?,?,?,?) as n "
                        + "on duplicate key update address = n.address, key_enc = n.key_enc, problem = null, "
                        + "problem_text = null, problem_at = null, updated_at = n.updated_at, updated_by = n.updated_by",
                relay.row(), address, sealedKey, Timestamp.from(now), adminId);
    }

    public void problem(Relay relay, RelaySender.Problem problem, String text, Instant now) {
        String cut = text == null || text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
        jdbc.update("update mail_resend set problem = ?, problem_text = ?, problem_at = ? where id = ?",
                problem.name(), cut, Timestamp.from(now), relay.row());
    }

    public void works(Relay relay) {
        jdbc.update("update mail_resend set problem = null, problem_text = null, problem_at = null "
                + "where id = ? and problem is not null", relay.row());
    }

    /** @return false when there was none */
    public boolean delete(Relay relay) {
        return jdbc.update("delete from mail_resend where id = ?", relay.row()) > 0;
    }
}
