package com.maxsolch.shop.order.infra;

import com.maxsolch.shop.order.domain.ChatUnread;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Table {@code order_chat_reads}: how far each admin has read each order chat. */
@Repository
public class OrderChatReadStore {

    private final JdbcTemplate jdbc;

    public OrderChatReadStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Order id (UUID string) → messages unread for this admin, in one grouped query. */
    public Map<String, Long> unreadByOrder(long adminId, Instant since) {
        Map<String, Long> out = new HashMap<>();
        jdbc.query("select m.order_id, count(*) from order_messages m where " + ChatUnread.FOR_ADMIN_SQL
                        + " group by m.order_id",
                rs -> {
                    out.put(UuidUtil.toString(rs.getBytes(1)), rs.getLong(2));
                }, adminId, Timestamp.from(since));
        return out;
    }

    /** The last message of the chat this admin has read; 0 when none. */
    public long lastRead(long adminId, byte[] orderId, Instant since) {
        Long id = jdbc.queryForObject("select greatest("
                        + "coalesce((select last_message_id from order_chat_reads where admin_id = ? and order_id = ?), 0), "
                        + "coalesce((select max(id) from order_messages where order_id = ? and created_at < ?), 0))",
                Long.class, adminId, orderId, orderId, Timestamp.from(since));
        return id == null ? 0 : id;
    }

    /** This admin has read everything the customer wrote in the chat so far. */
    public void markRead(long adminId, byte[] orderId, Instant now) {
        Long last = jdbc.queryForObject("select max(id) from order_messages where order_id = ? and sender_type = 'CUSTOMER'",
                Long.class, orderId);
        if (last != null) {
            put(adminId, orderId, last, now);
        }
    }

    /** The same for every chat unread for this admin; returns how many messages that was. */
    public int markAllRead(long adminId, Instant since, Instant now) {
        record Unread(byte[] orderId, long lastId, int count) {
        }
        List<Unread> chats = jdbc.query("select m.order_id, max(m.id), count(*) from order_messages m where "
                        + ChatUnread.FOR_ADMIN_SQL + " group by m.order_id",
                (rs, i) -> new Unread(rs.getBytes(1), rs.getLong(2), rs.getInt(3)), adminId, Timestamp.from(since));
        chats.forEach(c -> put(adminId, c.orderId(), c.lastId(), now));
        return chats.stream().mapToInt(Unread::count).sum();
    }

    /** Never moves back: two open windows may report in any order. */
    private void put(long adminId, byte[] orderId, long lastId, Instant now) {
        jdbc.update("insert into order_chat_reads (admin_id, order_id, last_message_id, read_at) values (?,?,?,?) as n "
                        + "on duplicate key update last_message_id = greatest(order_chat_reads.last_message_id, n.last_message_id), "
                        + "read_at = n.read_at",
                adminId, orderId, lastId, Timestamp.from(now));
    }
}
