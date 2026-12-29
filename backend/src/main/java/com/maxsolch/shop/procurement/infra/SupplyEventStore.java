package com.maxsolch.shop.procurement.infra;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * The events of the supplies: the history of a supply and, in the same rows, the commands already done. Plain JDBC on purpose:
 * a repeated command must not poison the session of the transaction it loses in.
 */
@Repository
public class SupplyEventStore {

    /** What else an event is found by: a position, a box, the words of a supplier, a serial number. */
    public record Marks(Long lineId, Long boxId, byte[] memoryKey, byte[] serialKey) {
        public static final Marks NONE = new Marks(null, null, null, null);
    }

    /** @param supplyId null — a command that belongs to no supply */
    public record Entry(Long supplyId, long version, Long actorId, String actorKey, byte[] commandKey, byte[] requestHash, String type,
                        String reason, String after, String response, Instant at, Marks marks) {
    }

    public record Done(Long supplyId, byte[] requestHash, String response) {
    }

    public record Row(long id, Long supplyId, long version, Long actorId, String type, String reason, String after, Instant at) {
    }

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(rs.getLong("id"), rs.getObject("supply_id", Long.class), rs.getLong("version"),
            rs.getObject("actor_id", Long.class), rs.getString("event_type"), rs.getString("reason"), rs.getString("after_data"),
            rs.getTimestamp("created_at").toInstant());
    private static final String ROWS = "SELECT id, supply_id, version, actor_id, event_type, reason, after_data, created_at FROM supply_events ";

    private final JdbcTemplate jdbc;

    public SupplyEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Done> done(String actorKey, byte[] commandKey) {
        return jdbc.query("SELECT supply_id, request_hash, response_data FROM supply_events WHERE actor_key = ? AND command_key = ?",
                (rs, i) -> new Done(rs.getObject(1, Long.class), rs.getBytes(2), rs.getString(3)), actorKey, commandKey).stream().findFirst();
    }

    /** Throws {@link org.springframework.dao.DuplicateKeyException} when the command was done meanwhile. */
    public void add(Entry e) {
        jdbc.update("INSERT INTO supply_events (supply_id, version, actor_id, actor_key, command_key, request_hash, event_type, reason, "
                        + "after_data, response_data, created_at, line_id, box_id, memory_key, serial_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                e.supplyId(), e.version(), e.actorId(), e.actorKey(), e.commandKey(), e.requestHash(), e.type(), e.reason(), e.after(),
                e.response(), Timestamp.from(e.at()), e.marks().lineId(), e.marks().boxId(), e.marks().memoryKey(), e.marks().serialKey());
    }

    public Optional<Row> one(long supplyId, long eventId) {
        return jdbc.query(ROWS + "WHERE id = ? AND supply_id = ?", ROW, eventId, supplyId).stream().findFirst();
    }

    /** The last event of one of these kinds. */
    public Optional<Row> last(long supplyId, List<String> types) {
        List<Object> args = new ArrayList<>(types);
        args.addFirst(supplyId);
        return jdbc.query(ROWS + "WHERE supply_id = ? AND event_type IN (" + String.join(", ", Collections.nCopies(types.size(), "?"))
                + ") ORDER BY id DESC LIMIT 1", ROW, args.toArray()).stream().findFirst();
    }

    /** What happened after this version, the newest first. */
    public List<Row> since(long supplyId, long version) {
        return jdbc.query(ROWS + "WHERE supply_id = ? AND version > ? ORDER BY id DESC LIMIT 20", ROW, supplyId, version);
    }

    /** @param before the id of the last event already shown */
    public List<Row> history(long supplyId, long before, int limit) {
        return jdbc.query(ROWS + "WHERE supply_id = ? AND id < ? ORDER BY id DESC LIMIT ?", ROW, supplyId, before, limit);
    }
}
