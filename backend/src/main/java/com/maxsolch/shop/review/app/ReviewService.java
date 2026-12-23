package com.maxsolch.shop.review.app;

import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.catalog.domain.ProductBrief;
import com.maxsolch.shop.review.domain.ReviewStatus;
import com.maxsolch.shop.review.infra.ProductReviewRepository;
import com.maxsolch.shop.catalog.app.ProductBriefs;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.PendingLine;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.app.ReviewDtos.PublicReview;
import com.maxsolch.shop.review.app.ReviewDtos.ReviewPage;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.review.app.ReviewDtos.Summary;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.platform.error.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Product reviews: who may write one (own DELIVERED order, one per line), premoderation, the
 * product rating aggregate, and the personal bonus code for the first published review of an order.
 * See docs/ORDERS-SUPPORT-REVIEWS.md, phase C.
 */
@Slf4j
@Service
public class ReviewService {

    public static final int MAX_PAGE_SIZE = 50;

    private final ProductReviewRepository reviews;
    private final OrderLookup orders;
    private final ProductBriefs briefs;
    private final SettingsService settings;
    private final ReviewWriter writer;
    private final ReviewMapper mapper;
    private final ReviewPublishing publishing;
    private final ReviewBonus bonus;
    private final ReviewPhotos photos;

    public ReviewService(ProductReviewRepository reviews, OrderLookup orders, ProductBriefs briefs,
                         SettingsService settings, ReviewWriter writer, ReviewMapper mapper,
                         ReviewPublishing publishing, ReviewBonus bonus, ReviewPhotos photos) {
        this.reviews = reviews;
        this.orders = orders;
        this.briefs = briefs;
        this.settings = settings;
        this.writer = writer;
        this.mapper = mapper;
        this.publishing = publishing;
        this.bonus = bonus;
        this.photos = photos;
    }

    public boolean enabled() {
        return settings.get(ReviewSettings.REVIEWS_ENABLED, true);
    }

    // ================================================================== public

    @Transactional(readOnly = true)
    public ReviewPage publicPage(String idOrSlug, int page, int size) {
        byte[] productId = resolveProduct(idOrSlug);
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(MAX_PAGE_SIZE, size <= 0 ? 10 : size));
        Page<ProductReview> found = reviews.findByProductIdAndStatus(productId, ReviewStatus.PUBLISHED,
                PageRequest.of(p, s, Sort.by(Sort.Order.desc("publishedAt"), Sort.Order.desc("id"))));
        Map<Long, OrderItem> lines = mapper.linesOf(found.getContent());
        Map<Long, List<Photo>> pictures = mapper.photosOf(found.getContent());
        List<PublicReview> items = found.getContent().stream()
                .map(r -> new PublicReview(r.getId(), r.getAuthorName(), r.getRating(), r.getText(),
                        ReviewMapper.variantOf(lines.get(r.getOrderItemId())), r.getCreatedAt(), r.getPublishedAt(),
                        r.getAdminReply(), r.getAdminReplyAt(), pictures.getOrDefault(r.getId(), List.of())))
                .toList();
        return new ReviewPage(UuidUtil.toString(productId), summary(productId), items, p, s,
                found.getTotalPages(), found.getTotalElements(), bonus.offers());
    }

    /** Average, count and the 1★..5★ distribution of the published reviews. */
    @Transactional(readOnly = true)
    public Summary summary(byte[] productId) {
        long[] dist = new long[5];
        long count = 0;
        long sum = 0;
        for (Object[] row : reviews.distribution(productId)) {
            int rating = ((Number) row[0]).intValue();
            long n = ((Number) row[1]).longValue();
            if (rating >= 1 && rating <= 5) {
                dist[rating - 1] += n;
                count += n;
                sum += (long) rating * n;
            }
        }
        Double avg = count == 0 ? null : Math.round(sum * 100.0 / count) / 100.0;
        return new Summary(avg, count, Arrays.stream(dist).boxed().toList());
    }

    private byte[] resolveProduct(String idOrSlug) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            throw new DomainException.NotFound(ReviewError.PRODUCT_NOT_FOUND);
        }
        String key = idOrSlug.trim();
        if (key.length() == 36) {
            try {
                return UuidUtil.toBytes(key);
            } catch (IllegalArgumentException ignored) {
                // a slug that happens to be 36 characters long
            }
        }
        return briefs.idBySlug(key).orElseThrow(() -> new DomainException.NotFound(ReviewError.PRODUCT_NOT_FOUND));
    }

    // ================================================================== customer

    /** Lines of my delivered orders without a review yet; {@code orderId} narrows to one order. */
    @Transactional(readOnly = true)
    public List<PendingLine> pendingLines(long userId, String orderId) {
        if (!enabled()) {
            return List.of();
        }
        byte[] only = orderId == null || orderId.isBlank() ? null : parseUuid(orderId);
        List<Order> delivered = orders.ofUser(userId).stream()
                .filter(o -> o.getStatus() == OrderStatus.DELIVERED)
                .filter(o -> only == null || Arrays.equals(o.getId(), only))
                .toList();
        List<OrderItem> candidates = new ArrayList<>();
        for (Order o : delivered) {
            for (OrderItem i : o.getItems()) {
                if (ReviewRules.isReviewableLine(i)) {
                    candidates.add(i);
                }
            }
        }
        if (candidates.isEmpty()) {
            return List.of();
        }
        Set<Long> reviewed = new HashSet<>(reviews.reviewedItemIds(
                candidates.stream().map(OrderItem::getId).toList()));
        Map<String, ProductBrief> infos = briefs.briefs(candidates.stream().map(OrderItem::getProductId).toList());
        Map<String, BonusOffers> offers = bonus.offersFor(userId, delivered.stream().map(Order::getId).toList());
        List<PendingLine> out = new ArrayList<>();
        for (OrderItem i : candidates) {
            if (reviewed.contains(i.getId())) {
                continue;
            }
            ProductBrief info = infos.get(UuidUtil.toString(i.getProductId()));
            Order o = i.getOrder();
            out.add(new PendingLine(i.getId(), UuidUtil.toString(o.getId()), UuidUtil.toString(i.getProductId()),
                    info == null ? null : info.slug(), ReviewMapper.titleOf(i, info), i.getVariantNameSnapshot(),
                    info == null ? null : info.imageUrl(), o.getDeliveredAt(),
                    offers.get(UuidUtil.toString(o.getId()))));
        }
        return out;
    }

    /**
     * Writes a review of one of my order lines — or edits my own review while it is still PENDING.
     * With premoderation off the review is published at once (and may earn the bonus).
     * READ_COMMITTED for the reasons in {@link ReviewWriter}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubmitResult submit(long userId, SubmitRequest req) {
        if (!enabled()) {
            throw new DomainException.BadRequest(ReviewError.REVIEWS_DISABLED);
        }
        ProductReview saved = writer.save(userId, req);
        Bonus earned = saved.getStatus() == ReviewStatus.PUBLISHED ? publishing.afterPublish(List.of(saved)) : null;
        return new SubmitResult(mapper.toMine(saved), earned);
    }

    /**
     * Adds photos to my review, also to a published one: they are visible at once and may earn the bonus or make the
     * unused one bigger. READ_COMMITTED for the same reason as {@link #submit}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubmitResult addPhotos(long userId, long reviewId, List<Long> photoIds) {
        if (!enabled()) {
            throw new DomainException.BadRequest(ReviewError.REVIEWS_DISABLED);
        }
        // The order before the review, as when the whole order is sent.
        reviews.orderIdOf(reviewId).ifPresent(bonus::lockOrder);
        ProductReview own = reviews.findByIdForUpdate(reviewId)
                .filter(r -> r.getUserId() != null && r.getUserId() == userId)
                .orElseThrow(() -> new DomainException.NotFound(ReviewError.REVIEW_NOT_FOUND));
        if (!mapper.acceptsPhotos(own)) {
            throw new DomainException.BadRequest(ReviewError.PHOTOS_NOT_ACCEPTED);
        }
        int added = photos.attach(reviewId, userId, photoIds);
        Bonus earned = added > 0 && own.getStatus() == ReviewStatus.PUBLISHED ? publishing.afterPublish(List.of(own)) : null;
        return new SubmitResult(mapper.toMine(own), earned);
    }

    @Transactional(readOnly = true)
    public List<MyReview> myReviews(long userId) {
        return mapper.toMine(reviews.findByUserIdOrderByCreatedAtDesc(userId));
    }

    /** My personal promo codes (review bonuses), newest first. */
    public List<Bonus> bonuses(long userId) {
        return bonus.bonuses(userId);
    }

    private static byte[] parseUuid(String id) {
        try {
            return UuidUtil.toBytes(id.trim());
        } catch (IllegalArgumentException e) {
            throw new DomainException.NotFound(ReviewError.REVIEW_NOT_FOUND);
        }
    }
}
