package com.maxsolch.shop.order.domain;

/**
 * When a customer's message in an order chat is unread for one admin: the admin has not opened the chat since, and no
 * admin has answered after it. So a colleague who only reads leaves the chat lit for the others, and a colleague who
 * answers puts it out for everybody.
 */
public final class ChatUnread {

    /**
     * The condition on {@code order_messages m}. Parameters in order: the admin id, the moment the admin appeared (the
     * chats before it are not news for a new admin).
     */
    public static final String FOR_ADMIN_SQL = "m.sender_type = 'CUSTOMER' "
            + "and m.id > coalesce((select r.last_message_id from order_chat_reads r "
            + "where r.admin_id = ? and r.order_id = m.order_id), 0) "
            + "and m.created_at >= ? "
            + "and not exists (select 1 from order_messages a "
            + "where a.order_id = m.order_id and a.sender_type = 'ADMIN' and a.id > m.id)";

    private ChatUnread() {
    }
}
