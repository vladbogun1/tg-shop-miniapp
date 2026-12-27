package com.maxsolch.shop.marketing.domain;

import java.time.Instant;

/** A marked link ({@code ad_links}). The code never changes: it is already printed in someone's ad. */
public record AdLink(long id, String code, String name, AdPlacement placement, AdTarget target, byte[] targetId,
                     String targetQuery, String locale, boolean system, Instant createdAt, Instant archivedAt) {

    /** Collects TikTok clicks that carry no code of ours. */
    public static final String UNMARKED_TIKTOK = "tiktok";
}
