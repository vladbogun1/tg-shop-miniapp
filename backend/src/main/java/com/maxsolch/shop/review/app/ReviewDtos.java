package com.maxsolch.shop.review.app;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

/** Wire shapes of the reviews API (public, customer, admin). Ids of products/orders are UUID strings. */
public final class ReviewDtos {

    private ReviewDtos() {
    }

    // ------------------------------------------------------------------ public

    /**
     * Rating summary of a product.
     *
     * @param distribution counts of 1★..5★, index 0 = 1★
     */
    public record Summary(@Nullable Double avg, long count, List<Long> distribution) {
    }

    /** A photo of a review; {@code key} is an object key, like a product's {@code imageUrl}. */
    public record Photo(long id, String key) {
    }

    /** A review bonus: the percent and its ceiling in kopecks ("−5% (до 100 ₴)"), 0 = none. */
    public record BonusOffer(int percent, long maxDiscountMinor) {
    }

    /** What a review earns with a photo and without one; null = nothing. */
    public record BonusOffers(@Nullable BonusOffer withPhoto, @Nullable BonusOffer withoutPhoto) {
    }

    /** A published review as everybody sees it. {@code author} empty = "a customer". */
    public record PublicReview(long id, String author, int rating, String text, @Nullable String variantName,
                               Instant createdAt, @Nullable Instant publishedAt, @Nullable String adminReply, @Nullable Instant adminReplyAt,
                               List<Photo> photos) {
    }

    /** {@code GET /api/public/products/{idOrSlug}/reviews}. {@code offers}: the bonus a first review of an order earns. */
    public record ReviewPage(String productId, Summary summary, List<PublicReview> items, int page, int size,
                             int totalPages, long total, BonusOffers offers) {
    }

    /** One quote of the site's home-page reviews ribbon: the review plus the product it is about. */
    public record FeedReview(long id, String author, int rating, String text, @Nullable Instant publishedAt,
                             String productTitle, @Nullable String productSlug, @Nullable String imageUrl,
                             List<Photo> photos) {
    }

    /** {@code GET /api/public/reviews/latest}: shop-wide summary and the newest quotes. */
    public record ReviewFeed(Summary summary, List<FeedReview> items) {
    }

    // ------------------------------------------------------------------ customer

    /**
     * {@code POST /api/me/reviews}: a new review of an order line, or an edit of an own PENDING one.
     *
     * @param photoIds photos from {@code POST /api/me/reviews/uploads} to add; null = none (an app of an older version)
     */
    public record SubmitRequest(Long orderItemId, Integer rating, String text, @Nullable List<Long> photoIds) {
    }

    /** {@code POST /api/me/reviews/{id}/photos}: uploaded photos to add to my review. */
    public record AddPhotosRequest(List<Long> photoIds) {
    }

    /** A line of a delivered order still waiting for a review; {@code offers}: what its review earns now. */
    public record PendingLine(long orderItemId, String orderId, String productId, @Nullable String productSlug,
                              String title, @Nullable String variantName, @Nullable String imageUrl, @Nullable Instant deliveredAt,
                              BonusOffers offers) {
    }

    /** A size of the order's bonus: what so many of its products reviewed with a photo give; 0 = texts only. */
    public record BonusStep(int photoReviews, BonusOffer offer) {
    }

    /**
     * The promo code of a delivered order.
     *
     * @param code  the code the order has, or null
     * @param steps the sizes it can have, from the smallest; empty = the reviews change nothing any more (the bonus is
     *              switched off, or the code is used or expired)
     * @param reached how many of the steps, from the first, the code already covers
     */
    public record OrderBonus(@Nullable Bonus code, List<BonusStep> steps, int reached) {
    }

    /** A product of a delivered order; {@code review}: what I wrote about it, or null. */
    public record OrderReviewLine(long orderItemId, String productId, @Nullable String productSlug, String title,
                                  @Nullable String variantName, @Nullable String imageUrl, @Nullable MyReview review) {
    }

    /** A delivered order as something to review: its products and its promo code. */
    public record OrderReviews(String orderId, @Nullable Instant deliveredAt, List<OrderReviewLine> lines,
                               OrderBonus bonus) {
    }

    /** {@code POST /api/me/reviews/orders/{orderId}}: reviews of any of the products, sent together. */
    public record SubmitOrderRequest(List<SubmitRequest> items) {
    }

    /**
     * One of my reviews, with its moderation status.
     *
     * @param canAddPhotos whether photos can still be added
     * @param photoOffer   what the first photo would earn (a new bonus or a bigger one); null = nothing
     */
    public record MyReview(long id, long orderItemId, @Nullable String orderId, String productId, @Nullable String productSlug,
                           String title, @Nullable String variantName, @Nullable String imageUrl, int rating, String text,
                           @Schema(allowableValues = {"PENDING", "PUBLISHED", "HIDDEN"}) String status, boolean editable, @Nullable String adminReply, Instant createdAt,
                           @Nullable Instant publishedAt, List<Photo> photos, boolean canAddPhotos,
                           @Nullable BonusOffer photoOffer) {
    }

    /** Answer to a sent review or added photos: the review, and the bonus code if this earned or grew one. */
    public record SubmitResult(MyReview review, @Nullable Bonus bonus) {
    }

    /**
     * A personal promo code of mine.
     *
     * @param state ACTIVE | USED | EXPIRED
     */
    /**
     * A personal promo code. {@code source}: REVIEW_BONUS (for a review) or GIFT_CASE (a case prize,
     * docs/GIFT-CASE.md); {@code amountMinor} — a fixed discount when {@code percent} is 0;
     * {@code maxDiscountMinor} — the ceiling of the discount (V63, "−5% (до 100 ₴)"), 0 = none.
     */
    public record Bonus(String code, int percent, @Nullable Instant expiresAt, @Schema(allowableValues = {"ACTIVE", "USED", "EXPIRED"}) String state, @Nullable String orderId,
                        @Nullable Instant createdAt, @Nullable String source, long amountMinor, long maxDiscountMinor) {
    }

    // ------------------------------------------------------------------ admin

    /** A review row in the admin «Отзывы» list. */
    public record AdminReview(long id, @Schema(allowableValues = {"PENDING", "PUBLISHED", "HIDDEN"}) String status,
                              int rating, String text, String author,
                              String productId, @Nullable String productTitle, @Nullable String productSlug,
                              @Nullable String variantName, @Nullable String orderId, @Nullable String orderShortId,
                              @Nullable Long userId, @Nullable String customerName,
                              @Nullable String adminReply, @Nullable Instant adminReplyAt, Instant createdAt,
                              @Nullable Instant updatedAt, @Nullable Instant publishedAt, List<Photo> photos) {
    }

    /** Page of the admin list with per-status counts (the filter chips). */
    public record AdminPage(List<AdminReview> items, int page, int size, int totalPages, long total,
                            long pendingCount, long publishedCount, long hiddenCount) {
    }

    /** {@code POST /api/admin/reviews/{id}/reply}; blank text removes the reply. */
    public record ReplyRequest(String text) {
    }
}
