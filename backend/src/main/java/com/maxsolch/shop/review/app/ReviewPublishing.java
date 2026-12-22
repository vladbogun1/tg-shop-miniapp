package com.maxsolch.shop.review.app;

import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.review.infra.ReviewStore;
import com.maxsolch.shop.catalog.app.ProductBriefs;
import com.maxsolch.shop.catalog.domain.ProductBrief;
import com.maxsolch.shop.site.app.SiteRevalidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * What follows a change in the visible reviews of a product — from the customer's own submit (no premoderation)
 * and from moderation alike: the rating aggregate, the cached copies of it, the site page, and the bonus.
 */
@Slf4j
@Component
public class ReviewPublishing {

    private final ReviewStore store;
    private final ProductBriefs products;
    private final ReviewMapper mapper;
    private final ReviewBonus bonus;
    private final ReviewPhotos photos;
    private final SiteRevalidator siteRevalidator;
    private final DomainEvents events;

    public ReviewPublishing(ReviewStore store, ProductBriefs products, ReviewMapper mapper, ReviewBonus bonus,
                            ReviewPhotos photos, SiteRevalidator siteRevalidator, DomainEvents events) {
        this.store = store;
        this.products = products;
        this.mapper = mapper;
        this.bonus = bonus;
        this.photos = photos;
        this.siteRevalidator = siteRevalidator;
        this.events = events;
    }

    /**
     * A review became visible, or a visible one got photos: the product rating and every cached copy of it change,
     * and the order's bonus is brought to what the review earns.
     *
     * @return the bonus issued or grown now, or null
     */
    Bonus afterPublish(ProductReview review) {
        ratingChanged(review.getProductId());
        return bonus.settle(review, photos.has(review.getId()));
    }

    /** Recompute the aggregate now; drop the catalog caches after commit and rebuild the site page. */
    void ratingChanged(byte[] productId) {
        ReviewStore.Rating rating = store.ratingOf(productId);
        products.setRating(productId, rating.count(), rating.avg());
        ProductBrief info = mapper.infoOf(productId);
        events.publish(new ReviewEvents.RatingChanged(productId));
        if (info != null && info.slug() != null) {
            try {
                siteRevalidator.revalidate(List.of("/product/" + info.slug(), "/"));
            } catch (RuntimeException e) {
                log.warn("Site revalidation after a review failed: {}", e.toString());
            }
        }
    }
}
