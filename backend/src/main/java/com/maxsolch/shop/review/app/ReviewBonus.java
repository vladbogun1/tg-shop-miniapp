package com.maxsolch.shop.review.app;

import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.promo.app.PromoCodes;
import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffer;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.order.app.OrderReviewMarks;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The personal promo code an order earns with its published reviews: what is promised, what is given, and the
 * customer's list of such codes. There are two sizes, a smaller one for a text and a bigger one once a review of the
 * order has a photo; it is one code per order, which grows to the bigger size while it is unused.
 */
@Slf4j
@Component
public class ReviewBonus {

    private final OrderReviewMarks orderMarks;
    private final SettingsService settings;
    private final PromoCodes promoCodes;
    private final DomainEvents events;
    private final Clock clock;

    public ReviewBonus(OrderReviewMarks orderMarks, SettingsService settings, PromoCodes promoCodes, DomainEvents events,
                       Clock clock) {
        this.orderMarks = orderMarks;
        this.settings = settings;
        this.promoCodes = promoCodes;
        this.events = events;
        this.clock = clock;
    }

    // ================================================================== what is promised

    /** What a review of an order without a bonus yet earns now. */
    public BonusOffers offers() {
        BonusOffer withPhoto = offer(settings.get(ReviewSettings.REVIEWS_BONUS_PERCENT, 5),
                settings.get(ReviewSettings.REVIEWS_BONUS_MAX_UAH, 100));
        BonusOffer withoutPhoto = offer(settings.get(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_PERCENT, 2),
                settings.get(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_MAX_UAH, 40));
        // The photo size switched off in the settings must not cost the customer the bonus for the text.
        return new BonusOffers(withPhoto != null ? withPhoto : withoutPhoto, withoutPhoto);
    }

    private static BonusOffer offer(int percent, int maxUah) {
        return ReviewRules.bonusEnabled(percent) ? new BonusOffer(percent, ReviewRules.bonusMaxMinor(maxUah)) : null;
    }

    /**
     * What each of the customer's orders can still earn, by order id (UUID string): both sizes before the first
     * bonus; after it only the photo one, and only while the code would really grow.
     */
    Map<String, BonusOffers> offersFor(long userId, Collection<byte[]> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        BonusOffers fresh = offers();
        Set<String> claimed = orderMarks.withBonus(orderIds);
        Map<String, PromoCode> codes = new HashMap<>();
        if (!claimed.isEmpty()) {
            promoCodes.ownedBy(userId).stream()
                    .filter(p -> PromoCode.SOURCE_REVIEW_BONUS.equals(p.getSource()) && p.getSourceOrderId() != null)
                    .forEach(p -> codes.put(UuidUtil.toString(p.getSourceOrderId()), p));
        }
        Instant now = clock.instant();
        Map<String, BonusOffers> out = new HashMap<>();
        for (byte[] orderId : orderIds) {
            String id = UuidUtil.toString(orderId);
            PromoCode code = codes.get(id);
            boolean grows = code != null && fresh.withPhoto() != null
                    && code.canGrowTo(fresh.withPhoto().percent(), fresh.withPhoto().maxDiscountMinor(), now);
            out.put(id, !claimed.contains(id) ? fresh : new BonusOffers(grows ? fresh.withPhoto() : null, null));
        }
        return out;
    }

    // ================================================================== what is given

    /**
     * Brings the order's bonus to what its published review deserves: issues the code (once per order, an atomic flag
     * on the order; personal, single use, valid {@code reviews.bonusValidDays}), or grows the one it has when the
     * review has a photo. Safe to call again. The DM goes out after the commit.
     *
     * @param withPhoto whether the review has a photo
     * @return the bonus issued or grown now, or null when nothing changed
     */
    Bonus settle(ProductReview review, boolean withPhoto) {
        BonusOffer offer = withPhoto ? offers().withPhoto() : offers().withoutPhoto();
        if (offer == null || review.getOrderId() == null) {
            return null;
        }
        Instant now = clock.instant();
        if (orderMarks.claimBonus(review.getOrderId(), now)) {
            return issue(review, offer, now);
        }
        return withPhoto ? grow(review, offer, now) : null;
    }

    private Bonus issue(ProductReview review, BonusOffer offer, Instant now) {
        PromoCode saved = promoCodes.save(PromoCode.personalOneTime(uniqueCode(), review.getUserId(), offer.percent(), 0,
                offer.maxDiscountMinor(),
                ReviewRules.bonusExpiry(now, settings.get(ReviewSettings.REVIEWS_BONUS_VALID_DAYS, 60)),
                PromoCode.SOURCE_REVIEW_BONUS, review.getOrderId()));
        events.publish(new ReviewEvents.BonusIssued(chatOf(review), saved.getCode(), saved.getDiscountPercent(),
                saved.getMaxDiscountMinor(), saved.getExpiresAt()));
        log.info("Review bonus {} issued to {} for order {}", saved.getCode(), review.getUserId(),
                UuidUtil.toString(review.getOrderId()));
        return new Bonus(saved.getCode(), saved.getDiscountPercent(), saved.getExpiresAt(), "ACTIVE",
                UuidUtil.toString(review.getOrderId()), now, PromoCode.SOURCE_REVIEW_BONUS, 0, saved.getMaxDiscountMinor());
    }

    private Bonus grow(ProductReview review, BonusOffer offer, Instant now) {
        PromoCode grown = promoCodes.grow(review.getUserId(), PromoCode.SOURCE_REVIEW_BONUS, review.getOrderId(),
                offer.percent(), offer.maxDiscountMinor(), now).orElse(null);
        if (grown == null) {
            return null;
        }
        events.publish(new ReviewEvents.BonusGrown(chatOf(review), grown.getCode(), grown.getDiscountPercent(),
                grown.getMaxDiscountMinor(), grown.getExpiresAt()));
        log.info("Review bonus {} of {} grown to {}%", grown.getCode(), review.getUserId(), grown.getDiscountPercent());
        return toBonus(grown, now);
    }

    private static Long chatOf(ProductReview review) {
        return review.getTgUserId() != null ? review.getTgUserId() : review.getUserId();
    }

    private String uniqueCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            String code = ReviewRules.bonusCode();
            if (promoCodes.find(code).isEmpty()) {
                return code;
            }
        }
        throw new IllegalStateException("could not generate a unique bonus code");
    }

    // ================================================================== my codes

    /** My personal promo codes (review bonuses), newest first. */
    @Transactional(readOnly = true)
    public List<Bonus> bonuses(long userId) {
        Instant now = clock.instant();
        return promoCodes.ownedBy(userId).stream().map(p -> toBonus(p, now)).toList();
    }

    static Bonus toBonus(PromoCode p, Instant now) {
        String state;
        if (p.getMaxUses() != null && p.getUsesCount() >= p.getMaxUses()) {
            state = "USED";
        } else if (!p.isActive() || p.isExpiredAt(now)) {
            state = "EXPIRED";
        } else {
            state = "ACTIVE";
        }
        return new Bonus(p.getCode(), p.getDiscountPercent(), p.getExpiresAt(), state,
                p.getSourceOrderId() == null ? null : UuidUtil.toString(p.getSourceOrderId()),
                p.getCreatedAt(), p.getSource(), p.getDiscountAmountMinor(), p.getMaxDiscountMinor());
    }
}
