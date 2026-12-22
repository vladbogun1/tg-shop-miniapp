package com.maxsolch.shop.review.domain;

import java.time.Instant;
import java.util.List;

/** What happened in the reviews, for the listeners that run after the commit (DM, push, cache reset). */
public final class ReviewEvents {

    private ReviewEvents() {
    }

    /** A review is waiting for moderation. */
    public record PendingForModeration(String productTitle, int rating, long pendingCount) {
    }

    /** The author earned a personal bonus code. */
    public record BonusIssued(Long tgUserId, String code, int percent, long maxMinor, Instant expiresAt) {
    }

    /** The author's unused code became bigger: a photo was added. */
    public record BonusGrown(Long tgUserId, String code, int percent, long maxMinor, Instant expiresAt) {
    }

    /** Photos were taken off reviews; their files are no longer needed. */
    public record PhotosDeleted(List<String> objectKeys) {
    }

    /** A product's published reviews changed, so its cached rating is stale. */
    public record RatingChanged(byte[] productId) {
    }
}
