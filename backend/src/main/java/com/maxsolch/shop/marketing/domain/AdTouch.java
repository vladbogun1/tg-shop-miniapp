package com.maxsolch.shop.marketing.domain;

import java.time.Duration;
import java.time.Instant;

/** One visit from an ad ({@code ad_touches}); {@code id} is the random key the browser keeps. */
public record AdTouch(byte[] id, long linkId, String surface, String ttclid, String landingPath, Long telegramUserId,
                      Instant clickedAt, String consent) {

    /** Null means the visitor said nothing: TikTok may be told, as the privacy page says. */
    public static final String GRANTED = "GRANTED";
    public static final String DENIED = "DENIED";

    /** An order counts as brought by the last ad click of this many days before it. */
    public static final Duration ATTRIBUTION_WINDOW = Duration.ofDays(7);
    /** Opening the same link again within this time is the same visit. */
    public static final Duration SAME_VISIT = Duration.ofMinutes(30);

    /** Whether an order placed at this moment may count as brought by this visit. */
    public boolean covers(Instant orderedAt) {
        return !clickedAt.isAfter(orderedAt) && !clickedAt.isBefore(orderedAt.minus(ATTRIBUTION_WINDOW));
    }

    public boolean sendable() {
        return ttclid != null && !DENIED.equals(consent);
    }
}
