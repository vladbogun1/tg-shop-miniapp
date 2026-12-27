package com.maxsolch.shop.marketing.domain;

import java.time.Instant;

/** The ad a paid or unpaid order came from ({@code order_attribution}); written once, never re-decided. */
public record OrderAttribution(byte[] orderId, long linkId, byte[] touchId, Instant clickedAt, Instant orderedAt,
                               byte[] inheritedFrom) {

    /** The mark of the order another one was merged into, which had none of its own. */
    public OrderAttribution inheritedBy(byte[] targetId, Instant targetOrderedAt) {
        return new OrderAttribution(targetId, linkId, touchId, clickedAt, targetOrderedAt, orderId);
    }
}
