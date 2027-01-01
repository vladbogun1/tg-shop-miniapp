package com.maxsolch.shop.it;

import com.maxsolch.shop.inbox.app.InboxDtos;
import com.maxsolch.shop.inbox.app.InboxService;
import com.maxsolch.shop.order.app.AdminChatReads;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** «Прочитано» in an order chat is each admin's own; an answer of any admin puts the chat out for all. */
class AdminChatReadsIT extends AbstractMysqlIT {

    private static final long NASTYA = 811L;
    private static final long MAXIM = 812L;
    private static final long NEWCOMER = 813L;

    @Autowired
    AdminChatReads reads;
    @Autowired
    InboxService inbox;
    @MockitoBean
    CurrentActor actor;

    private String order;
    private byte[] orderId;

    @BeforeEach
    void setUp() {
        cleanUp();
        admin(NASTYA, "now() - interval 1 year");
        admin(MAXIM, "now() - interval 1 year");
        admin(NEWCOMER, "now() + interval 1 minute");
        order = newOrder();
        orderId = UuidUtil.toBytes(order);
        when(actor.isPresent()).thenReturn(true);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from order_messages");
        jdbc.update("delete from order_chat_reads");
        jdbc.update("delete from admin_users where telegram_user_id in (?, ?, ?)", NASTYA, MAXIM, NEWCOMER);
    }

    private void admin(long id, String createdAt) {
        jdbc.update("insert into admin_users (telegram_user_id, name, role, active, created_at) values (?, ?, 'ADMIN', true, "
                + createdAt + ")", id, "admin " + id);
    }

    private String newOrder() {
        String id = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into orders (id, customer_name, customer_phone, total_minor, currency, status, created_at) "
                + "values (uuid_to_bin(?), 'Покупатель', '+380000000000', 1000, 'UAH', 'SHIPPED', now())", id);
        return id;
    }

    private void message(String sender) {
        jdbc.update("insert into order_messages (order_id, sender_type, sender_id, type, text, created_at) "
                + "values (uuid_to_bin(?), ?, 1, 'TEXT', 'текст', now())", order, sender);
    }

    private void as(long admin) {
        when(actor.userId()).thenReturn(admin);
    }

    private long unread(long admin) {
        as(admin);
        long onCard = reads.unreadByOrder().getOrDefault(order, 0L);
        assertThat(reads.totalUnread()).isEqualTo(onCard);
        assertThat(chatsInInbox()).as("«Внимание» agrees with the card").hasSize(onCard > 0 ? 1 : 0);
        return onCard;
    }

    private List<InboxDtos.Item> chatsInInbox() {
        return inbox.inbox().groups().stream().flatMap(g -> g.items().stream())
                .filter(i -> "CHAT".equals(i.type()) && order.equals(i.entityId())).toList();
    }

    private void read(long admin) {
        as(admin);
        reads.markRead(orderId);
    }

    @Test
    void aColleagueWhoOnlyReadsLeavesTheChatUnreadForTheOthers() {
        message("CUSTOMER");
        message("CUSTOMER");

        read(NASTYA);

        assertThat(unread(NASTYA)).isZero();
        assertThat(unread(MAXIM)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from order_messages where read_at is null", Long.class))
                .as("the customer sees ✓✓ after the first reader").isZero();
    }

    @Test
    void anAnswerPutsTheChatOutForAllUntilTheNextMessage() {
        message("CUSTOMER");
        read(NASTYA);
        message("SYSTEM");
        assertThat(unread(MAXIM)).as("a system card is not an answer").isEqualTo(1);

        message("ADMIN");
        assertThat(unread(MAXIM)).isZero();

        message("CUSTOMER");
        assertThat(unread(MAXIM)).isEqualTo(1);
        assertThat(unread(NASTYA)).isEqualTo(1);
    }

    @Test
    void readAllIsForTheActingAdminOnly() {
        message("CUSTOMER");
        message("CUSTOMER");

        as(NASTYA);
        assertThat(reads.markAllRead()).isEqualTo(2);

        assertThat(unread(NASTYA)).isZero();
        assertThat(unread(MAXIM)).isEqualTo(2);
    }

    @Test
    void chatsFromBeforeANewAdminAreNotUnreadForThem() {
        message("CUSTOMER");

        assertThat(unread(NEWCOMER)).isZero();
        long last = jdbc.queryForObject("select max(id) from order_messages", Long.class);
        assertThat(reads.lastRead(orderId)).isEqualTo(last);
        as(MAXIM);
        assertThat(reads.lastRead(orderId)).isZero();
        read(MAXIM);
        assertThat(reads.lastRead(orderId)).isEqualTo(last);
    }

    @Test
    void withoutAnAdminTheChatCountsUntilTheFirstReader() {
        message("CUSTOMER");
        when(actor.isPresent()).thenReturn(false);
        assertThat(chatsInInbox()).hasSize(1);

        when(actor.isPresent()).thenReturn(true);
        read(NASTYA);
        when(actor.isPresent()).thenReturn(false);
        assertThat(chatsInInbox()).isEmpty();
    }

    @Test
    void theUnreadMapHoldsOnlyOrdersWithUnreadMessages() {
        as(MAXIM);
        assertThat(reads.unreadByOrder()).isEqualTo(Map.of());
    }
}
