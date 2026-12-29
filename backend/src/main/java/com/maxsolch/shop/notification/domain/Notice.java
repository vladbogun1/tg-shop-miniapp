package com.maxsolch.shop.notification.domain;

/**
 * One message waiting in {@code notification_outbox} (V126): what kind it is, whom it is for and the facts it was
 * written for, as JSON of the module that owns the kind. The text itself is written only when the message goes out.
 */
public record Notice(long id, String kind, long recipientId, String payload, int attempts) {
}
