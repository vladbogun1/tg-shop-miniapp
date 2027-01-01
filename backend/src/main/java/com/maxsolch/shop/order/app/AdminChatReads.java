package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.SenderType;
import com.maxsolch.shop.order.infra.OrderChatReadStore;
import com.maxsolch.shop.order.infra.OrderMessageRepository;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * «Прочитано» of the acting admin in the order chats. Every admin has their own (see
 * {@link com.maxsolch.shop.order.domain.ChatUnread}); the shared {@code read_at} of a message only tells the customer
 * that the shop has seen it (✓✓), so the first reader sets it.
 */
@Service
public class AdminChatReads {

    private final OrderChatReadStore store;
    private final OrderMessageRepository messages;
    private final AdminDirectory admins;
    private final CurrentActor actor;
    private final Clock clock;

    public AdminChatReads(OrderChatReadStore store, OrderMessageRepository messages, AdminDirectory admins,
                          CurrentActor actor, Clock clock) {
        this.store = store;
        this.messages = messages;
        this.admins = admins;
        this.actor = actor;
        this.clock = clock;
    }

    /** Order id (UUID string) → messages unread for the acting admin; orders without any are absent. */
    @Transactional(readOnly = true)
    public Map<String, Long> unreadByOrder() {
        long me = actor.userId();
        return store.unreadByOrder(me, admins.memberSince(me));
    }

    @Transactional(readOnly = true)
    public long totalUnread() {
        return unreadByOrder().values().stream().mapToLong(Long::longValue).sum();
    }

    /** The last message of the chat the acting admin has read; 0 when none. */
    @Transactional(readOnly = true)
    public long lastRead(byte[] orderId) {
        long me = actor.userId();
        return store.lastRead(me, orderId, admins.memberSince(me));
    }

    @Transactional
    public void markRead(byte[] orderId) {
        Instant now = clock.instant();
        store.markRead(actor.userId(), orderId, now);
        messages.markRead(orderId, SenderType.CUSTOMER, Long.MAX_VALUE, now);
    }

    /** «Прочитать всё», for the acting admin only; returns how many messages were unread. */
    @Transactional
    public int markAllRead() {
        long me = actor.userId();
        Instant now = clock.instant();
        int marked = store.markAllRead(me, admins.memberSince(me), now);
        messages.markAllRead(SenderType.CUSTOMER, now);
        return marked;
    }
}
