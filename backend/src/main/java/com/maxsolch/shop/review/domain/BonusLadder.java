package com.maxsolch.shop.review.domain;

/**
 * The ceiling of an order's review bonus by the number of its products reviewed with a photo: the first gives
 * {@code baseMinor}, each next one {@code stepMinor} more, up to {@code topMinor}. Kopecks.
 *
 * @param baseMinor 0 = the bonus has no ceiling, so there is nothing to raise
 * @param topMinor  below the base = the ceiling does not grow
 */
public record BonusLadder(long baseMinor, long stepMinor, long topMinor) {

    /** The ceiling with this many products reviewed with a photo; 0 = none. */
    public long ceiling(long photoReviews) {
        if (baseMinor <= 0) {
            return 0;
        }
        long raised = baseMinor + Math.max(0, stepMinor) * Math.max(0, photoReviews - 1);
        return Math.max(baseMinor, Math.min(raised, topMinor));
    }
}
