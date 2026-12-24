package com.maxsolch.shop.review.app;

import com.maxsolch.shop.customer.app.Customers;
import com.maxsolch.shop.customer.domain.User;
import com.maxsolch.shop.order.app.OrderLines;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.review.domain.ReviewStatus;
import com.maxsolch.shop.review.infra.ProductReviewRepository;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Checks and saves what a customer wrote about one line of their order. What follows a review that is visible at once
 * (rating, bonus) is up to the caller, who may be saving several: {@link ReviewPublishing#afterPublish}.
 *
 * <p>Runs in the caller's READ_COMMITTED transaction: what a parallel request has just saved must be seen after
 * waiting for its lock, and there are no gap locks for customers writing at the same moment to deadlock on.
 */
@Component
class ReviewWriter {

    private final ProductReviewRepository reviews;
    private final OrderLines orderLines;
    private final Customers users;
    private final SettingsService settings;
    private final ReviewBonus bonus;
    private final ReviewPhotos photos;
    private final DomainEvents events;
    private final Clock clock;

    ReviewWriter(ProductReviewRepository reviews, OrderLines orderLines, Customers users, SettingsService settings,
                 ReviewBonus bonus, ReviewPhotos photos, DomainEvents events, Clock clock) {
        this.reviews = reviews;
        this.orderLines = orderLines;
        this.users = users;
        this.settings = settings;
        this.bonus = bonus;
        this.photos = photos;
        this.events = events;
        this.clock = clock;
    }

    /** A new review of the line, or an edit of the customer's own one while it is still PENDING. */
    ProductReview save(long userId, SubmitRequest req) {
        if (req == null || req.orderItemId() == null) {
            throw new DomainException.BadRequest(ReviewError.NOT_REVIEWABLE);
        }
        int rating = req.rating() == null ? 0 : req.rating();
        String text = req.text() == null ? "" : req.text().trim();
        Optional<ProductReview> existing = reviews.findByOrderItemId(req.orderItemId());
        ProductReview saved = existing.isPresent() ? edit(existing.get(), userId, rating, text)
                : create(userId, req.orderItemId(), rating, text);
        photos.attach(saved.getId(), userId, req.photoIds());
        return saved;
    }

    private ProductReview edit(ProductReview own, long userId, int rating, String text) {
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
        return saved;
    }

    private ProductReview create(long userId, long orderItemId, int rating, String text) {
        OrderItem item = orderLines.find(orderItemId)
                .orElseThrow(() -> new DomainException.BadRequest(ReviewError.NOT_YOUR_PRODUCT));
        Order order = item.getOrder();
        ReviewRules.Eligibility eligibility = ReviewRules.eligibility(order, item, userId, false);
        if (eligibility != ReviewRules.Eligibility.OK) {
            throw new DomainException.BadRequest(eligibility.error());
        }
        validate(rating, text);
        Instant now = clock.instant();
        requireDailyRoom(userId, order.getId(), now);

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
        if (status == ReviewStatus.PENDING) {
            events.publish(new ReviewEvents.PendingForModeration(item.getTitleSnapshot(), rating,
                    reviews.countByStatus(ReviewStatus.PENDING)));
        }
        return saved;
    }

    /** Reviews of the same order are not counted: they are bounded by its lines, and a long order is sent as one. */
    private void requireDailyRoom(long userId, byte[] orderId, Instant now) {
        int maxPerDay = settings.get(ReviewSettings.REVIEWS_MAX_PER_DAY, 10);
        if (maxPerDay > 0 && reviews.countByUserIdAndCreatedAtAfterAndOrderIdNot(userId, now.minus(Duration.ofDays(1)),
                orderId) >= maxPerDay) {
            throw new DomainException.BadRequest(ReviewError.TOO_MANY_PER_DAY, maxPerDay);
        }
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
}
