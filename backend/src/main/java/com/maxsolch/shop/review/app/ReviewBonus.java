package com.maxsolch.shop.review.app;

import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.promo.app.PromoCodes;
import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffer;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.app.ReviewDtos.BonusStep;
import com.maxsolch.shop.review.app.ReviewDtos.OrderBonus;
import com.maxsolch.shop.review.domain.BonusLadder;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.order.app.OrderReviewMarks;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The personal promo code an order earns with its published reviews: what is promised, what is given, and the
 * customer's list of such codes. It is one code per order, whose size follows from the published reviews of the order:
 * small for a text, bigger once a product has a photo, with a higher ceiling for each further product with one
 * ({@link BonusLadder}). While unused, the code grows with them; it never shrinks.
 */
@Slf4j
@Component
public class ReviewBonus {

    private final OrderReviewMarks orderMarks;
    private final SettingsService settings;
    private final PromoCodes promoCodes;
    private final ReviewPhotos photos;
    private final DomainEvents events;
    private final Clock clock;

    public ReviewBonus(OrderReviewMarks orderMarks, SettingsService settings, PromoCodes promoCodes, ReviewPhotos photos,
                       DomainEvents events, Clock clock) {
        this.orderMarks = orderMarks;
        this.settings = settings;
        this.promoCodes = promoCodes;
        this.photos = photos;
        this.events = events;
        this.clock = clock;
    }

    // ================================================================== what is promised

    /** What the first review of an order earns now. */
    public BonusOffers offers() {
        return new BonusOffers(size(1), size(0));
    }

    /** The bonus of an order with this many products reviewed with a photo; 0 = texts only. Null = none. */
    private BonusOffer size(long photoReviews) {
        int photoPercent = settings.get(ReviewSettings.REVIEWS_BONUS_PERCENT, 5);
        // The photo size switched off in the settings must not cost the customer the bonus for the text.
        if (photoReviews == 0 || !ReviewRules.bonusEnabled(photoPercent)) {
            int percent = settings.get(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_PERCENT, 2);
            return ReviewRules.bonusEnabled(percent)
                    ? new BonusOffer(percent, uahSetting(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_MAX_UAH, 40)) : null;
        }
        BonusLadder ladder = new BonusLadder(uahSetting(ReviewSettings.REVIEWS_BONUS_MAX_UAH, 100),
                uahSetting(ReviewSettings.REVIEWS_BONUS_NEXT_PHOTO_UAH, 50),
                uahSetting(ReviewSettings.REVIEWS_BONUS_TOP_UAH, 200));
        return new BonusOffer(photoPercent, ladder.ceiling(photoReviews));
    }

    private long uahSetting(String key, int fallback) {
        return ReviewRules.bonusMaxMinor(settings.get(key, fallback));
    }

    /**
     * What the next review of each of the customer's orders earns, by order id (UUID string): both sizes before the
     * first bonus; after it only the one with a photo, and only while the code would really grow.
     */
    Map<String, BonusOffers> offersFor(long userId, Collection<byte[]> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> photoReviews = photos.publishedWithPhoto(orderIds);
        BonusOffer textOnly = size(0);
        Set<String> claimed = orderMarks.withBonus(orderIds);
        Map<String, PromoCode> codes = claimed.isEmpty() ? Map.of() : codesByOrder(userId);
        Instant now = clock.instant();
        Map<String, BonusOffers> out = new HashMap<>();
        for (byte[] orderId : orderIds) {
            String id = UuidUtil.toString(orderId);
            BonusOffer next = size(photoReviews.getOrDefault(id, 0L) + 1);
            PromoCode code = codes.get(id);
            boolean grows = code != null && next != null
                    && code.canGrowTo(next.percent(), next.maxDiscountMinor(), now);
            out.put(id, !claimed.contains(id) ? new BonusOffers(next, textOnly)
                    : new BonusOffers(grows ? next : null, null));
        }
        return out;
    }

    /**
     * The code of each order and the sizes it can have.
     *
     * @param photoReviews by order id (UUID string): how many of its products have or can get a photo
     */
    Map<String, OrderBonus> ofOrders(long userId, Map<String, Integer> photoReviews) {
        Set<String> claimed = orderMarks.withBonus(photoReviews.keySet().stream().map(UuidUtil::toBytes).toList());
        Map<String, PromoCode> codes = claimed.isEmpty() ? Map.of() : codesByOrder(userId);
        Instant now = clock.instant();
        Map<String, OrderBonus> out = new HashMap<>();
        photoReviews.forEach((id, most) -> {
            PromoCode code = codes.get(id);
            Bonus given = code == null ? null : toBonus(code, now);
            boolean open = given == null ? !claimed.contains(id) : "ACTIVE".equals(given.state());
            List<BonusStep> steps = open ? steps(most) : List.of();
            int reached = code == null ? 0 : (int) steps.stream()
                    .filter(s -> !code.canGrowTo(s.offer().percent(), s.offer().maxDiscountMinor(), now)).count();
            out.put(id, new OrderBonus(given, steps, reached));
        });
        return out;
    }

    /** The different sizes an order gets with 0, 1, … {@code most} products reviewed with a photo. */
    private List<BonusStep> steps(int most) {
        List<BonusStep> out = new ArrayList<>();
        for (int n = 0; n <= most; n++) {
            BonusOffer offer = size(n);
            if (offer != null && (out.isEmpty() || !out.get(out.size() - 1).offer().equals(offer))) {
                out.add(new BonusStep(n, offer));
            }
        }
        return out;
    }

    private Map<String, PromoCode> codesByOrder(long userId) {
        Map<String, PromoCode> codes = new HashMap<>();
        promoCodes.ownedBy(userId).stream()
                .filter(p -> PromoCode.SOURCE_REVIEW_BONUS.equals(p.getSource()) && p.getSourceOrderId() != null)
                .forEach(p -> codes.put(UuidUtil.toString(p.getSourceOrderId()), p));
        return codes;
    }

    // ================================================================== what is given

    /**
     * Makes the reviews of one order wait for each other until the end of the transaction. Taken before the review is
     * saved: its foreign key alone puts a shared lock on the order, and two reviews sent together would then deadlock
     * on claiming the bonus.
     */
    void lockOrder(byte[] orderId) {
        if (orderId != null) {
            orderMarks.lock(orderId);
        }
    }

    /**
     * Brings the order's bonus to what its published reviews deserve: issues the code (once per order, an atomic flag
     * on the order; personal, single use, valid {@code reviews.bonusValidDays}), or grows the one it has. Safe to call
     * again. The DM goes out after the commit.
     *
     * <p>Runs in the caller's READ_COMMITTED transaction: the reviews are counted again once the order or the code is
     * locked, so of two reviews sent together the second one counts both.
     *
     * @param review the review that has just been published or got photos
     * @return the bonus issued or grown now, or null when nothing changed
     */
    Bonus settle(ProductReview review) {
        if (review.getOrderId() == null || earned(review) == null) {
            return null;
        }
        Instant now = clock.instant();
        return orderMarks.claimBonus(review.getOrderId(), now) ? issue(review, earned(review), now) : grow(review);
    }

    /** What the published reviews of this review's order deserve at the moment. */
    private BonusOffer earned(ProductReview review) {
        return size(photos.publishedWithPhoto(List.of(review.getOrderId()))
                .getOrDefault(UuidUtil.toString(review.getOrderId()), 0L));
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

    private Bonus grow(ProductReview review) {
        PromoCode code = promoCodes.lockIssuedFor(review.getUserId(), PromoCode.SOURCE_REVIEW_BONUS, review.getOrderId())
                .orElse(null);
        Instant now = clock.instant(); // after the wait for the lock: the code may have expired meanwhile
        BonusOffer offer = earned(review);
        if (code == null || offer == null || !code.growTo(offer.percent(), offer.maxDiscountMinor(), now)) {
            return null;
        }
        PromoCode grown = promoCodes.save(code);
        events.publish(new ReviewEvents.BonusGrown(chatOf(review), grown.getCode(), grown.getDiscountPercent(),
                grown.getMaxDiscountMinor(), grown.getExpiresAt()));
        log.info("Review bonus {} of {} grown to {}", grown.getCode(), review.getUserId(),
                ReviewRules.discountRu(grown.getDiscountPercent(), grown.getMaxDiscountMinor()));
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
