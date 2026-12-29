package com.maxsolch.shop.notification.domain;

/** A message was put into the outbox: published in the same transaction, wakes the sender once it is committed. */
public record OutboxFilled(String kind) {
}
