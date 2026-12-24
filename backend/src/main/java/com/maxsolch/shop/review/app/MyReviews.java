package com.maxsolch.shop.review.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.OrderReviews;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ReviewRules;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The customer writing a review: submits it for the current customer and leaves the «Журнал → Бот и сайт» line. */
@Service
public class MyReviews {

    private final ReviewService reviews;
    private final OrderReviewing orders;
    private final ReviewPhotos photos;
    private final CurrentActor actor;
    private final ActivityLog activity;

    public MyReviews(ReviewService reviews, OrderReviewing orders, ReviewPhotos photos, CurrentActor actor, ActivityLog activity) {
        this.reviews = reviews;
        this.orders = orders;
        this.photos = photos;
        this.actor = actor;
        this.activity = activity;
    }

    /** Uploads a photo for a review being written; nothing is journaled until a review takes it. */
    public Photo uploadPhoto(UploadedFile file) {
        if (!reviews.enabled()) {
            throw new DomainException.BadRequest(ReviewError.REVIEWS_DISABLED);
        }
        return photos.upload(actor.userId(), file);
    }

    public SubmitResult addPhotos(long reviewId, List<Long> photoIds) {
        SubmitResult result = reviews.addPhotos(actor.userId(), reviewId, photoIds);
        journalPhotos(result.review(), result.bonus());
        return result;
    }

    public SubmitResult submit(SubmitRequest req) {
        SubmitResult result = journalRefusal(() -> reviews.submit(actor.userId(), req));
        journalReview(result.review(), result.bonus());
        return result;
    }

    /** Reviews of several products of one order; the journal gets a line for each, the last one with the bonus. */
    public OrderReviews submitOrder(String orderId, List<SubmitRequest> items) {
        OrderReviewing.Sent sent = journalRefusal(() -> orders.submit(actor.userId(), orderId, items));
        Set<Long> photosOnly = items.stream().filter(i -> i.rating() == null).map(SubmitRequest::orderItemId)
                .collect(Collectors.toSet());
        for (int i = 0; i < sent.reviews().size(); i++) {
            MyReview review = sent.reviews().get(i);
            Bonus earned = i == sent.reviews().size() - 1 ? sent.earned() : null;
            if (photosOnly.contains(review.orderItemId())) {
                journalPhotos(review, earned);
            } else {
                journalReview(review, earned);
            }
        }
        return sent.order();
    }

    private <T> T journalRefusal(Supplier<T> send) {
        try {
            return send.get();
        } catch (RuntimeException e) {
            activity.record(activity.fromRequest("REVIEW_FAILED")
                    .text("Отзыв не принят: " + e.getMessage()).rejected(e));
            throw e;
        }
    }

    private void journalPhotos(MyReview r, Bonus bonus) {
        activity.record(activity.fromRequest("REVIEW_PHOTOS_ADDED")
                .order(r.orderId())
                .text("Фото к отзыву на «" + r.title() + "», всего " + r.photos().size()
                        + (bonus != null ? " · бонус теперь −" + discount(bonus) : ""))
                .detail("reviewId", r.id())
                .detail("photos", r.photos().size()));
    }

    private void journalReview(MyReview r, Bonus bonus) {
        activity.record(activity.fromRequest("REVIEW_SUBMITTED")
                .order(r.orderId())
                .text("Отзыв " + "★".repeat(Math.max(0, Math.min(5, r.rating()))) + " на «" + r.title() + "»"
                        + (r.photos().isEmpty() ? "" : " · фото: " + r.photos().size())
                        + (bonus != null ? " · бонус −" + discount(bonus) : ""))
                .detail("reviewId", r.id())
                .detail("rating", r.rating())
                .detail("status", r.status()));
    }

    private static String discount(Bonus bonus) {
        return ReviewRules.discountRu(bonus.percent(), bonus.maxDiscountMinor());
    }
}
