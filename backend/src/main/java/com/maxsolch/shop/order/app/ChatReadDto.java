package com.maxsolch.shop.order.app;

/** How far the acting admin has read an order chat: {@code lastReadMessageId} is 0 when nothing was read. */
public record ChatReadDto(long lastReadMessageId) {
}
