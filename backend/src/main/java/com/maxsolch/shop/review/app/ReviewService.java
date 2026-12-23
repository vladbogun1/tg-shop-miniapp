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
import com.maxsolch.shop.customer.domain.User;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.customer.app.Customers;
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
import com.maxsolch.shop.order.app.OrderLines;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.review.domain.ReviewEvents;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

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
    private final OrderLines orderLines;
    private final Customers users;
    private final ProductBriefs briefs;
    private final SettingsService settings;
    private final Messages messages;
    private final ReviewMapper mapper;
    private final ReviewPublishing publishing;
    private final ReviewBonus bonus;
    private final ReviewPhotos photos;
    private final DomainEvents events;
    private final Clock clock;

    public ReviewService(ProductReviewRepository reviews, OrderLookup orders, OrderLines orderLines,
                         Customers users, ProductBriefs briefs, SettingsService settings, Messages messages,
                         ReviewMapper mapper, ReviewPublishing publishing, ReviewBonus bonus, ReviewPhotos photos,
                         DomainEvents events,
                         Clock clock) {
        this.reviews = reviews;
        this.orders = orders;
        this.orderLines = orderLines;
        this.users = users;
        this.briefs = briefs;
        this.settings = settings;
        this.messages = messages;
        this.mapper = mapper;
        this.publishing = publishing;
        this.bonus = bonus;
        this.photos = photos;
        this.events = events;
        this.clock = clock;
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
     * READ_COMMITTED: what a parallel request has just saved must be seen after waiting for its lock, and there are
     * no gap locks for customers writing at the same moment to deadlock on.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubmitResult submit(long userId, SubmitRequest req) {
        if (!enabled()) {
            throw new DomainException.BadRequest(ReviewError.REVIEWS_DISABLED);
        }
        if (req == null || req.orderItemId() == null) {
            throw new DomainException.BadRequest(ReviewError.NOT_REVIEWABLE);
        }
        int rating = req.rating() == null ? 0 : req.rating();
        String text = req.text() == null ? "" : req.text().trim();

        Optional<ProductReview> existing = reviews.findByOrderItemId(req.orderItemId());
        if (existing.isPresent()) {
            ProductReview own = existing.get();
            if (own.getUserId() == null || own.getUserId() != userId) {
                throw new DomainException.BadRequest(ReviewError.ALREADY_REVIEWED);
            }
            if (own.getStatus() != ReviewStatus.PENDING) {
                throw new DomainException.BadRequest(ReviewError.NOT_EDITABLE);
            }
            validate(rating, text);
            own.setRating(rating);
            own.setText(text);
            ProductReview saved = reviews.saveAndFlush(own);
            reviews.findByIdForUpdate(saved.getId()); // two edits at once: the photo limit is counted one by one
            photos.attach(saved.getId(), userId, req.photoIds());
            return new SubmitResult(mapper.toMine(saved), null);
        }

        OrderItem item = orderLines.find(req.orderItemId())
                .orElseThrow(() -> new DomainException.BadRequest(ReviewError.NOT_YOUR_PRODUCT));
        Order order = item.getOrder();
        ReviewRules.Eligibility eligibility = ReviewRules.eligibility(order, item, userId, false);
        if (eligibility != ReviewRules.Eligibility.OK) {
            throw new DomainException.BadRequest(eligibility.error());
        }
        validate(rating, text);
        int maxPerDay = settings.get(ReviewSettings.REVIEWS_MAX_PER_DAY, 10);
        Instant now = clock.instant();
        if (maxPerDay > 0 && reviews.countByUserIdAndCreatedAtAfter(userId, now.minus(Duration.ofDays(1))) >= maxPerDay) {
            throw new DomainException.BadRequest(ReviewError.TOO_MANY_PER_DAY, maxPerDay);
        }

        ProductReview review = new ProductReview();
        review.setProductId(item.getProductId());
        review.setOrderId(order.getId());
        review.setOrderItemId(item.getId());
        review.setUserId(userId);
        review.setTgUserId(order.getTgUserId() != null ? order.getTgUserId() : userId);
        User user = users.findById(userId).orElse(null);
        review.setAuthorName(user == null ? "" : ReviewRules.authorName(user.getFirstName(), user.getLastName()));
        review.setRating(rating);
        review.setText(text);
        review.setCreatedAt(now);
        ReviewStatus status = ReviewRules.initialStatus(settings.get(ReviewSettings.REVIEWS_PREMODERATION, true));
        review.setStatus(status);
        if (status == ReviewStatus.PUBLISHED) {
            review.setPublishedAt(now);
        }
        bonus.lockOrder(order.getId());
        ProductReview saved;
        try {
            saved = reviews.saveAndFlush(review);
        } catch (DataIntegrityViolationException e) {
            // Two taps at once: the unique order_item_id let only one through.
            throw new DomainException.BadRequest(ReviewError.ALREADY_REVIEWED);
        }

        photos.attach(saved.getId(), userId, req.photoIds());
        Bonus issued = null;
        if (status == ReviewStatus.PUBLISHED) {
            issued = publishing.afterPublish(saved);
        } else {
            String title = item.getTitleSnapshot();
            long pending = reviews.countByStatus(ReviewStatus.PENDING);
            events.publish(new ReviewEvents.PendingForModeration(title, rating, pending));
        }
        return new SubmitResult(mapper.toMine(saved), issued);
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
        ProductReview own = reviews.findByIdForUpdate(reviewId)
                .filter(r -> r.getUserId() != null && r.getUserId() == userId)
                .orElseThrow(() -> new DomainException.NotFound(ReviewError.REVIEW_NOT_FOUND));
        if (!mapper.acceptsPhotos(own)) {
            throw new DomainException.BadRequest(ReviewError.PHOTOS_NOT_ACCEPTED);
        }
        int added = photos.attach(reviewId, userId, photoIds);
        Bonus earned = added > 0 && own.getStatus() == ReviewStatus.PUBLISHED ? publishing.afterPublish(own) : null;
        return new SubmitResult(mapper.toMine(own), earned);
    }

    private void validate(int rating, String text) {
        if (!ReviewRules.validRating(rating)) {
            throw new DomainException.BadRequest(ReviewError.RATING_OUT_OF_RANGE);
        }
        int minLength = settings.get(ReviewSettings.REVIEWS_MIN_LENGTH, 10);
        ReviewError problem = ReviewRules.textProblem(text, minLength);
        if (problem != null) {
            throw new DomainException.BadRequest(problem,
                    problem == ReviewError.TEXT_TOO_SHORT ? Math.max(1, minLength) : ReviewRules.MAX_TEXT);
        }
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
