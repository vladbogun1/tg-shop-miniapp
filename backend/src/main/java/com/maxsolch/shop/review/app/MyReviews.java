package com.maxsolch.shop.review.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ReviewRules;
import org.springframework.stereotype.Service;

import java.util.List;

/** The customer writing a review: submits it for the current customer and leaves the «Журнал → Бот и сайт» line. */
@Service
public class MyReviews {

    private final ReviewService reviews;
    private final ReviewPhotos photos;
    private final CurrentActor actor;
    private final ActivityLog activity;

    public MyReviews(ReviewService reviews, ReviewPhotos photos, CurrentActor actor, ActivityLog activity) {
        this.reviews = reviews;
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
        MyReview r = result.review();
        activity.record(activity.fromRequest("REVIEW_PHOTOS_ADDED")
                .order(r.orderId())
                .text("Фото к отзыву на «" + r.title() + "», всего " + r.photos().size()
                        + (result.bonus() != null ? " · бонус теперь −" + discount(result) : ""))
                .detail("reviewId", r.id())
                .detail("photos", r.photos().size()));
        return result;
    }

    private static String discount(SubmitResult result) {
        return ReviewRules.discountRu(result.bonus().percent(), result.bonus().maxDiscountMinor());
    }

    public SubmitResult submit(SubmitRequest req) {
        SubmitResult result;
        try {
            result = reviews.submit(actor.userId(), req);
        } catch (RuntimeException e) {
            activity.record(activity.fromRequest("REVIEW_FAILED")
                    .text("Отзыв не принят: " + e.getMessage()).rejected(e));
            throw e;
        }
        if (result != null && result.review() != null) {
            var r = result.review();
            activity.record(activity.fromRequest("REVIEW_SUBMITTED")
                    .order(r.orderId())
                    .text("Отзыв " + "★".repeat(Math.max(0, Math.min(5, r.rating()))) + " на «" + r.title() + "»"
                            + (r.photos().isEmpty() ? "" : " · фото: " + r.photos().size())
                            + (result.bonus() != null ? " · выдан бонус −" + discount(result) : ""))
                    .detail("reviewId", r.id())
                    .detail("rating", r.rating())
                    .detail("status", r.status()));
        }
        return result;
    }
}
