package com.maxsolch.shop.order.app;

import org.springframework.lang.Nullable;

/** What became of one order the customer asked to add; {@code problem} is a text for them, null = added. */
public record GuestOrderAdded(String orderId, @Nullable String problem) {
}
