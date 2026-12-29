package com.maxsolch.shop.mail.infra;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** Table {@code mail_account}: the mailbox entered in the admin panel, one row at most. The password is encrypted. */
@Repository
public class MailboxStore {

    public record Row(String address, String sealedPassword) {
    }

    private final JdbcTemplate jdbc;

    public MailboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Row> find() {
        return jdbc.query("select address, password_enc from mail_account where id = 1",
                (rs, i) -> new Row(rs.getString(1), rs.getString(2))).stream().findFirst();
    }

    public void save(Row row, long adminId, Instant now) {
        jdbc.update("insert into mail_account (id, address, password_enc, updated_at, updated_by) values (1,?,?,?,?) as n "
                        + "on duplicate key update address = n.address, password_enc = n.password_enc, "
                        + "updated_at = n.updated_at, updated_by = n.updated_by",
                row.address(), row.sealedPassword(), Timestamp.from(now), adminId);
    }

    /** @return false when there was none */
    public boolean delete() {
        return jdbc.update("delete from mail_account where id = 1") > 0;
    }
}
