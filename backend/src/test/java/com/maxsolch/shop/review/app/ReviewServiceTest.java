package com.maxsolch.shop.review.app;

import static com.maxsolch.shop.promo.domain.PromoCodes.with;
import static com.maxsolch.shop.promo.domain.PromoCodes.promo;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.review.domain.ReviewRulesTest;
import com.maxsolch.shop.review.domain.ReviewStatus;
import com.maxsolch.shop.media.app.CustomerPhotos;
import com.maxsolch.shop.review.infra.ProductReviewRepository;
import com.maxsolch.shop.review.infra.ReviewPhotoRepository;
import com.maxsolch.shop.review.infra.ReviewStore;
import com.maxsolch.shop.catalog.app.ProductBriefs;
import com.maxsolch.shop.order.app.OrderReviewMarks;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.order.infra.OrderItemRepository;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.OrderLines;
import com.maxsolch.shop.promo.app.PromoCodes;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.promo.infra.PromoCodeRepository;
import com.maxsolch.shop.customer.app.Customers;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.site.app.SiteRevalidator;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Writing a review, premoderation, and the bonus: one personal single-use code per order, issued
 * when the first review of the order becomes visible.
 */
@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    private static final long USER = 100L;
    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    @Mock
    ProductReviewRepository reviews;
    @Mock
    OrderItemRepository orderItems;
    @Mock
    OrderLookup orders;
    @Mock
    Customers users;
    @Mock
    PromoCodeRepository promoCodes;
    @Mock
    ReviewPhotoRepository photoRows;
    @Mock
    CustomerPhotos files;
    @Mock
    ReviewStore store;
    @Mock
    ProductBriefs briefs;
    @Mock
    OrderReviewMarks orderMarks;
    @Mock
    SettingsService settings;
    @Mock
    Messages messages;
    @Mock
    ReviewNotifier notifier;
    @Mock
    SiteRevalidator siteRevalidator;

    ReviewService service;
    ReviewModeration moderation;

    boolean premoderation = true;
    int bonusPercent = 5;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        // What @OnCommitted listeners do after the commit, run at once: the notifier is the only one that matters here.
        DomainEvents events = new DomainEvents(e -> {
            if (e instanceof ReviewEvents.BonusIssued b) {
                notifier.bonusIssued(b.tgUserId(), b.code(), b.percent(), b.maxMinor(), b.expiresAt());
            } else if (e instanceof ReviewEvents.PendingForModeration m) {
                notifier.pendingForModeration(m.productTitle(), m.rating(), m.pendingCount());
            }
        });
        OrderLines orderLines = new OrderLines(orderItems);
        ReviewPhotos photos = new ReviewPhotos(photoRows, orderLines, files, events, clock);
        ReviewBonus bonus = new ReviewBonus(orderMarks, settings, new PromoCodes(promoCodes), photos, events, clock);
        ReviewMapper mapper = new ReviewMapper(briefs, orderLines, users, photos, bonus, settings);
        ReviewPublishing publishing = new ReviewPublishing(store, briefs, mapper, bonus, siteRevalidator, events);
        ReviewWriter writer = new ReviewWriter(reviews, orderLines, users, settings, bonus, photos, events, clock);
        service = new ReviewService(reviews, orders, briefs, settings, writer, mapper, publishing, bonus, photos);
        moderation = new ReviewModeration(reviews, mapper, publishing, photos, clock);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_ENABLED), any(Boolean.class))).thenReturn(true);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_PREMODERATION), any(Boolean.class)))
                .thenAnswer(inv -> premoderation);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_BONUS_PERCENT), any(Integer.class)))
                .thenAnswer(inv -> bonusPercent);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_PERCENT), any(Integer.class)))
                .thenAnswer(inv -> bonusPercent == 0 ? 0 : 2);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_MAX_UAH), any(Integer.class))).thenReturn(40);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_BONUS_VALID_DAYS), any(Integer.class))).thenReturn(60);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_BONUS_MAX_UAH), any(Integer.class))).thenReturn(100);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_MIN_LENGTH), any(Integer.class))).thenReturn(10);
        lenient().when(settings.get(eq(ReviewSettings.REVIEWS_MAX_PER_DAY), any(Integer.class))).thenReturn(10);
        lenient().when(messages.current(anyString())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(reviews.saveAndFlush(any(ProductReview.class))).thenAnswer(inv -> {
            ProductReview r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(7L);
            }
            return r;
        });
        lenient().when(promoCodes.save(any(PromoCode.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(promoCodes.findByCode(anyString())).thenReturn(Optional.empty());
        lenient().when(briefs.briefs(any())).thenReturn(Map.of());
        lenient().when(store.ratingOf(any())).thenReturn(new ReviewStore.Rating(1, BigDecimal.valueOf(5)));
        lenient().when(users.findById(anyLong())).thenReturn(Optional.empty());
    }

    private OrderItem deliveredLine(long ownerId) {
        Order o = ReviewRulesTest.order(ownerId, OrderStatus.DELIVERED);
        OrderItem item = ReviewRulesTest.line(o, 11L);
        when(orderItems.findById(11L)).thenReturn(Optional.of(item));
        when(reviews.findByOrderItemId(11L)).thenReturn(Optional.empty());
        return item;
    }

    private static SubmitRequest request() {
        return new SubmitRequest(11L, 5, "Отличная мышь, рекомендую", null);
    }

    @Test
    void premoderationKeepsTheReviewPendingWithoutBonus() {
        deliveredLine(USER);

        SubmitResult result = service.submit(USER, request());

        assertThat(result.review().status()).isEqualTo("PENDING");
        assertThat(result.review().editable()).isTrue();
        assertThat(result.bonus()).isNull();
        verify(briefs, never()).setRating(any(), anyInt(), any());
        verify(orderMarks, never()).claimBonus(any(), any());
        verify(promoCodes, never()).save(any());
        verify(notifier).pendingForModeration(eq("Мышь"), eq(5), anyLong());
    }

    @Test
    void withoutPremoderationTheReviewIsPublishedAndEarnsAPersonalCode() {
        premoderation = false;
        OrderItem item = deliveredLine(USER);
        when(orderMarks.claimBonus(item.getOrder().getId(), NOW)).thenReturn(true);

        SubmitResult result = service.submit(USER, request());

        assertThat(result.review().status()).isEqualTo("PUBLISHED");
        verify(briefs).setRating(eq(item.getProductId()), eq(1), any());
        ArgumentCaptor<PromoCode> promo = ArgumentCaptor.forClass(PromoCode.class);
        verify(promoCodes).save(promo.capture());
        PromoCode code = promo.getValue();
        assertThat(code.getCode()).startsWith(ReviewRules.BONUS_PREFIX);
        assertThat(code.getDiscountPercent()).isEqualTo(2);
        assertThat(code.getMaxUses()).isEqualTo(1);
        assertThat(code.getOwnerUserId()).isEqualTo(USER);
        assertThat(code.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(60)));
        assertThat(code.getSource()).isEqualTo(PromoCode.SOURCE_REVIEW_BONUS);
        assertThat(code.getSourceOrderId()).isEqualTo(item.getOrder().getId());
        assertThat(result.bonus()).isNotNull();
        assertThat(result.bonus().code()).isEqualTo(code.getCode());
        assertThat(code.getMaxDiscountMinor()).isEqualTo(4_000); // reviews.bonusNoPhotoMaxDiscountUah = 40 ₴
        assertThat(result.bonus().maxDiscountMinor()).isEqualTo(4_000);
        verify(notifier).bonusIssued(eq(USER), eq(code.getCode()), eq(2), eq(4_000L), eq(code.getExpiresAt()));
    }

    @Test
    void onlyOneBonusPerOrder() {
        premoderation = false;
        OrderItem item = deliveredLine(USER);
        // Another review of the same order already claimed the bonus.
        when(orderMarks.claimBonus(item.getOrder().getId(), NOW)).thenReturn(false);

        SubmitResult result = service.submit(USER, request());

        assertThat(result.review().status()).isEqualTo("PUBLISHED");
        assertThat(result.bonus()).isNull();
        verify(promoCodes, never()).save(any());
        verify(notifier, never()).bonusIssued(any(), any(), any(Integer.class), anyLong(), any());
    }

    @Test
    void zeroPercentMeansNoBonus() {
        premoderation = false;
        bonusPercent = 0;
        deliveredLine(USER);

        SubmitResult result = service.submit(USER, request());

        assertThat(result.bonus()).isNull();
        verify(orderMarks, never()).claimBonus(any(), any());
        verify(promoCodes, never()).save(any());
    }

    @Test
    void adminPublishIssuesTheBonusOfTheFirstPublishedReview() {
        ProductReview pending = new ProductReview();
        pending.setId(3L);
        pending.setProductId(new byte[16]);
        pending.setOrderId(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16});
        pending.setUserId(USER);
        pending.setTgUserId(USER);
        pending.setRating(4);
        pending.setText("Хороший товар, всё ок");
        pending.setStatus(ReviewStatus.PENDING);
        when(reviews.findById(3L)).thenReturn(Optional.of(pending));
        when(orderMarks.claimBonus(pending.getOrderId(), NOW)).thenReturn(true);

        ReviewDtos.AdminReview published = moderation.publish(3L);

        assertThat(published.status()).isEqualTo("PUBLISHED");
        assertThat(pending.getPublishedAt()).isEqualTo(NOW);
        verify(briefs).setRating(eq(pending.getProductId()), eq(1), any());
        verify(promoCodes).save(any(PromoCode.class));

        // Publishing it again (already published) changes nothing and issues nothing.
        moderation.publish(3L);
        verify(promoCodes).save(any(PromoCode.class));
    }

    @Test
    void cannotReviewAnUndeliveredOrder() {
        Order o = ReviewRulesTest.order(USER, OrderStatus.SHIPPED);
        OrderItem item = ReviewRulesTest.line(o, 11L);
        when(orderItems.findById(11L)).thenReturn(Optional.of(item));
        when(reviews.findByOrderItemId(11L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(USER, request()))
                .isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(ReviewError.NOT_DELIVERED));
        verify(reviews, never()).saveAndFlush(any());
    }

    @Test
    void cannotReviewSomeoneElsesOrder() {
        deliveredLine(200L);

        assertThatThrownBy(() -> service.submit(USER, request()))
                .isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(ReviewError.NOT_YOUR_PRODUCT));
    }

    @Test
    void oneReviewPerLineButOwnPendingCanBeEdited() {
        ProductReview existing = new ProductReview();
        existing.setId(5L);
        existing.setProductId(new byte[16]);
        existing.setOrderItemId(11L);
        existing.setUserId(USER);
        existing.setRating(3);
        existing.setText("Сначала так себе было");
        existing.setStatus(ReviewStatus.PENDING);
        when(reviews.findByOrderItemId(11L)).thenReturn(Optional.of(existing));

        SubmitResult edited = service.submit(USER, request());
        assertThat(edited.review().rating()).isEqualTo(5);
        assertThat(existing.getText()).isEqualTo("Отличная мышь, рекомендую");

        // Published — no more edits; somebody else's — "already reviewed".
        existing.setStatus(ReviewStatus.PUBLISHED);
        assertThatThrownBy(() -> service.submit(USER, request())).satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(ReviewError.NOT_EDITABLE));
        existing.setUserId(200L);
        assertThatThrownBy(() -> service.submit(USER, request())).satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(ReviewError.ALREADY_REVIEWED));
    }

    @Test
    void textAndDailyLimitAreEnforced() {
        deliveredLine(USER);
        assertThatThrownBy(() -> service.submit(USER, new SubmitRequest(11L, 5, "мало", null)))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> service.submit(USER, new SubmitRequest(11L, 0, "Отличная мышь, рекомендую", null)))
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(ReviewError.RATING_OUT_OF_RANGE));

        when(reviews.countByUserIdAndCreatedAtAfterAndOrderIdNot(eq(USER), any(), any())).thenReturn(10L);
        assertThatThrownBy(() -> service.submit(USER, request())).isInstanceOf(DomainException.BadRequest.class);
        verify(reviews, never()).saveAndFlush(any());
    }

    @Test
    void bonusStates() {
        PromoCode p = promo().code("THANKS-ABCDEF").discountPercent(5).maxUses(1).expiresAt(NOW.plus(Duration.ofDays(1))).build();
        assertThat(ReviewBonus.toBonus(p, NOW).state()).isEqualTo("ACTIVE");
        assertThat(ReviewBonus.toBonus(p, NOW.plus(Duration.ofDays(2))).state()).isEqualTo("EXPIRED");
        with(p, b -> b.usesCount(1));
        assertThat(ReviewBonus.toBonus(p, NOW).state()).isEqualTo("USED");
    }

    @Test
    void adminListForOneProductCountsTabsOfThatProductOnly() {
        byte[] product = com.maxsolch.shop.platform.util.UuidUtil.randomBytes();
        String productId = com.maxsolch.shop.platform.util.UuidUtil.toString(product);
        when(reviews.findByProductIdAndStatus(any(), eq(ReviewStatus.PENDING), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        when(reviews.countByProductIdAndStatus(any(), eq(ReviewStatus.PENDING))).thenReturn(1L);
        when(reviews.countByProductIdAndStatus(any(), eq(ReviewStatus.PUBLISHED))).thenReturn(4L);
        when(reviews.countByProductIdAndStatus(any(), eq(ReviewStatus.HIDDEN))).thenReturn(0L);

        ReviewDtos.AdminPage page = moderation.adminList("PENDING", productId, 0, 30);

        assertThat(page.pendingCount()).isEqualTo(1);
        assertThat(page.publishedCount()).isEqualTo(4);
        assertThat(page.hiddenCount()).isZero();
        // Not the whole shop's counters.
        verify(reviews, never()).countByStatus(any());
    }
}
