package com.maxsolch.shop.marketing.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * One event for the ad network, waiting in {@code marketing_outbox}. {@code key} makes it unique (it is also the
 * {@code event_id}, so a repeated send is not counted twice). Holds nothing about the person: the click id stays in the
 * visit and is taken from there at the moment of sending.
 */
public record AdEvent(long id, String key, Type type, byte[] touchId, Payload payload, int attempts, Instant occurredAt) {

    /** Older events are useless for the ad network (and TikTok refuses them). */
    public static final Duration MAX_AGE = Duration.ofDays(6);
    private static final int MAX_ATTEMPTS = 10;

    /** Names of TikTok's standard events. */
    public enum Type {
        VIEW("ViewContent"),
        CART("AddToCart"),
        CHECKOUT("InitiateCheckout"),
        PURCHASE("Purchase");

        private final String wire;

        Type(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public record Item(String id, int quantity, long priceMinor) {
    }

    /** {@code valueMinor} is null when the event has no amount. */
    public record Payload(String path, Long valueMinor, List<Item> items) {
    }

    public boolean expired(Instant now) {
        return occurredAt.plus(MAX_AGE).isBefore(now);
    }

    public boolean lastAttempt() {
        return attempts + 1 >= MAX_ATTEMPTS;
    }

    /** 1, 2, 4 … minutes after a failure, at most 6 hours. */
    public Duration backoff() {
        return Duration.ofMinutes(Math.min(360, 1L << Math.min(attempts, 10)));
    }
}
