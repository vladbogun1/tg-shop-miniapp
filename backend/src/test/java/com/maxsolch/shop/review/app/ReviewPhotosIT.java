package com.maxsolch.shop.review.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.media.app.CustomerPhotos;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffer;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Photos of reviews and the two sizes of the bonus, end to end on a real MySQL; only the file storage is a mock. */
class ReviewPhotosIT extends AbstractMysqlIT {

    private static final BonusOffer WITH_PHOTO = new BonusOffer(5, 10_000);
    private static final BonusOffer WITHOUT_PHOTO = new BonusOffer(2, 4_000);
    private static final String TEXT = "Отличная мышь, рекомендую";

    private static long nextTg = 9_500_000_000_000L + (System.nanoTime() % 1_000_000) * 1000;

    @Autowired
    Checkout checkout;
    @Autowired
    ReviewService service;
    @Autowired
    ReviewModeration moderation;
    @Autowired
    ReviewListing listing;
    @Autowired
    ReviewFeedService feed;
    @Autowired
    ReviewPhotos photos;

    @MockitoBean
    ReviewNotifier notifier;
    @MockitoBean
    CustomerPhotos files;
    @MockitoSpyBean
    SettingsService settings;

    @Autowired
    com.maxsolch.shop.promo.app.PromoCodes promoCodes;
    @Autowired
    PlatformTransactionManager tx;

    private boolean premoderation;
    private int noPhotoPercent;
    private long tg;
    private Product product;
    private byte[] order;
    private long line;

    @BeforeEach
    void deliveredOrder() {
        premoderation = false;
        noPhotoPercent = 2;
        doAnswer(i -> premoderation).when(settings).get(eq(ReviewSettings.REVIEWS_PREMODERATION), anyBoolean());
        doAnswer(i -> noPhotoPercent).when(settings).get(eq(ReviewSettings.REVIEWS_BONUS_NO_PHOTO_PERCENT), anyInt());
        when(files.storeForReview(any())).thenAnswer(i -> "products/reviews/" + UUID.randomUUID() + "/photo.webp");
        tg = user();
        product = product(10_000, 50);
        order = checkout.createOrder(checkout(tg, "+380990" + (tg % 1_000_000), product, 1)).getId();
        jdbc.update("UPDATE orders SET status = 'DELIVERED', delivered_at = now(), user_id = ? WHERE id = ?", tg, order);
        line = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id = ? LIMIT 1", Long.class, order);
    }

    @AfterEach
    void noStraysForTheNextTest() {
        jdbc.update("DELETE FROM review_photos WHERE review_id IS NULL");
    }

    private long user() {
        long id = nextTg++;
        jdbc.update("INSERT INTO users (telegram_user_id, username, first_name, created_at, last_seen_at, is_premium, "
                + "bot_blocked) VALUES (?, ?, 'IT', now(), now(), false, false)", id, "ph_" + id);
        return id;
    }

    private long upload(long user) {
        return photos.upload(user, null).id();
    }

    private SubmitResult submit(Long... photoIds) {
        return service.submit(tg, new SubmitRequest(line, 5, TEXT, List.of(photoIds)));
    }

    private int codes() {
        return jdbc.queryForObject("SELECT count(*) FROM promo_codes WHERE source_order_id = ?", Integer.class, order);
    }

    private static void failsWith(ReviewError error, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(error));
    }

    @Test
    void aReviewWithAPhotoEarnsTheBigBonusAndShowsThePhotoAtOnce() {
        assertThat(service.pendingLines(tg, null)).singleElement()
                .satisfies(l -> assertThat(l.offers()).isEqualTo(new BonusOffers(WITH_PHOTO, WITHOUT_PHOTO)));
        long first = upload(tg);
        long second = upload(tg);

        SubmitResult sent = submit(second, first);

        assertThat(sent.bonus().percent()).isEqualTo(5);
        assertThat(sent.bonus().maxDiscountMinor()).isEqualTo(10_000);
        assertThat(sent.review().status()).isEqualTo("PUBLISHED");
        assertThat(sent.review().photoOffer()).isNull();
        var page = service.publicPage(UuidUtil.toString(product.getId()), 0, 10);
        assertThat(page.offers()).isEqualTo(new BonusOffers(WITH_PHOTO, WITHOUT_PHOTO));
        assertThat(page.items().get(0).photos()).extracting(Photo::id).containsExactly(second, first);
        assertThat(feed.latest(40, "uk").items()).filteredOn(q -> q.id() == sent.review().id()).singleElement()
                .satisfies(q -> assertThat(q.photos()).hasSize(2));
    }

    @Test
    void aTextEarnsTheSmallOneAndAPhotoAddedLaterMakesTheSameCodeBigger() {
        SubmitResult text = submit();
        assertThat(text.bonus().percent()).isEqualTo(2);
        assertThat(text.bonus().maxDiscountMinor()).isEqualTo(4_000);
        assertThat(text.review().canAddPhotos()).isTrue();
        assertThat(text.review().photoOffer()).isEqualTo(WITH_PHOTO);

        SubmitResult withPhoto = service.addPhotos(tg, text.review().id(), List.of(upload(tg)));

        assertThat(withPhoto.bonus().code()).isEqualTo(text.bonus().code());
        assertThat(withPhoto.bonus().percent()).isEqualTo(5);
        assertThat(withPhoto.bonus().maxDiscountMinor()).isEqualTo(10_000);
        assertThat(codes()).isEqualTo(1);
        assertThat(service.bonuses(tg)).singleElement().satisfies(b -> assertThat(b.percent()).isEqualTo(5));
        verify(notifier).on(any(com.maxsolch.shop.review.domain.ReviewEvents.BonusGrown.class));
        // the second photo changes nothing more
        assertThat(service.addPhotos(tg, text.review().id(), List.of(upload(tg))).bonus()).isNull();
    }

    /** Two lines of one order reviewed together: whoever comes second still finds the first one's code and grows it. */
    @Test
    void theSecondOfTwoSimultaneousReviewsSeesTheCodeIssuedAfterItsSnapshot() {
        long photo = upload(tg);
        SubmitResult text = new TransactionTemplate(tx).execute(outer -> {
            jdbc.queryForObject("SELECT count(*) FROM promo_codes", Integer.class); // the snapshot is taken here
            TransactionTemplate other = new TransactionTemplate(tx);
            other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            SubmitResult first = other.execute(s -> submit());
            assertThat(promoCodes.lockIssuedFor(tg, "REVIEW_BONUS", order).orElseThrow()
                    .growTo(5, 10_000, java.time.Instant.now())).isTrue();
            return first;
        });
        assertThat(text.bonus().percent()).isEqualTo(2);
        assertThat(service.bonuses(tg)).singleElement().satisfies(b -> assertThat(b.percent()).isEqualTo(5));
        assertThat(service.addPhotos(tg, text.review().id(), List.of(photo)).bonus()).isNull();
    }

    /** Several customers send their first review with a photo at the same moment: none of them may lose to a deadlock. */
    @Test
    void differentCustomersSendingPhotosTogetherDoNotBlockEachOther() throws Exception {
        int customers = 6;
        ExecutorService pool = Executors.newFixedThreadPool(customers);
        try {
            for (int round = 0; round < 5; round++) {
                List<Callable<SubmitResult>> sends = new ArrayList<>();
                CyclicBarrier together = new CyclicBarrier(customers);
                for (int i = 0; i < customers; i++) {
                    long who = user();
                    byte[] id = checkout.createOrder(checkout(who, "+380991" + (who % 1_000_000), product, 1)).getId();
                    jdbc.update("UPDATE orders SET status = 'DELIVERED', delivered_at = now(), user_id = ? WHERE id = ?",
                            who, id);
                    long item = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id = ?", Long.class, id);
                    long photo = upload(who);
                    sends.add(() -> {
                        together.await();
                        return service.submit(who, new SubmitRequest(item, 5, TEXT, List.of(photo)));
                    });
                }
                for (Future<SubmitResult> sent : pool.invokeAll(sends)) {
                    assertThat(sent.get().bonus().percent()).isEqualTo(5);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelAddsDoNotExceedTheLimit() throws Exception {
        long review = submit(upload(tg)).review().id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier together = new CyclicBarrier(2);
            List<Callable<SubmitResult>> adds = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                List<Long> three = List.of(upload(tg), upload(tg), upload(tg));
                adds.add(() -> {
                    together.await();
                    return service.addPhotos(tg, review, three);
                });
            }
            pool.invokeAll(adds);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM review_photos WHERE review_id = ?", Integer.class, review))
                .isEqualTo(4);
    }

    @Test
    void theTextBonusIsNotLostWhenThePhotoOneIsSwitchedOff() {
        doAnswer(i -> 0).when(settings).get(eq(ReviewSettings.REVIEWS_BONUS_PERCENT), anyInt());
        assertThat(submit(upload(tg)).bonus().percent()).isEqualTo(2);
    }

    @Test
    void aUsedCodeStaysAsItWasAndNothingIsPromised() {
        SubmitResult text = submit();
        jdbc.update("UPDATE promo_codes SET uses_count = 1 WHERE source_order_id = ?", (Object) order);

        assertThat(service.myReviews(tg).get(0).photoOffer()).isNull();
        assertThat(service.addPhotos(tg, text.review().id(), List.of(upload(tg))).bonus()).isNull();
        assertThat(service.bonuses(tg).get(0).percent()).isEqualTo(2);
        assertThat(service.myReviews(tg).get(0).photos()).hasSize(1);
    }

    @Test
    void withNoBonusForATextThePhotoIssuesTheCode() {
        noPhotoPercent = 0;
        SubmitResult text = submit();
        assertThat(text.bonus()).isNull();
        assertThat(text.review().photoOffer()).isEqualTo(WITH_PHOTO);

        assertThat(service.addPhotos(tg, text.review().id(), List.of(upload(tg))).bonus().percent()).isEqualTo(5);
        assertThat(codes()).isEqualTo(1);
    }

    @Test
    void aForeignTakenOrMissingPhotoRollsTheReviewBack() {
        long foreign = upload(user());
        failsWith(ReviewError.PHOTO_NOT_FOUND, () -> submit(foreign));
        failsWith(ReviewError.PHOTO_NOT_FOUND, () -> submit(-1L));
        assertThat(service.myReviews(tg)).isEmpty();
        assertThat(codes()).isZero();

        long own = upload(tg);
        long review = submit(own).review().id();
        failsWith(ReviewError.PHOTO_NOT_FOUND, () -> service.addPhotos(tg, review, List.of(own)));
        failsWith(ReviewError.REVIEW_NOT_FOUND, () -> service.addPhotos(user(), review, List.of(own)));
    }

    @Test
    void aReviewTakesFivePhotosAtMost() {
        long review = submit(upload(tg), upload(tg), upload(tg), upload(tg)).review().id();
        failsWith(ReviewError.TOO_MANY_PHOTOS, () -> service.addPhotos(tg, review, List.of(upload(tg), upload(tg))));
        assertThat(service.addPhotos(tg, review, List.of(upload(tg))).review().canAddPhotos()).isFalse();
    }

    @Test
    void premoderationHoldsPhotosWithTheReviewAndTakesNoneAfterTheCheck() {
        premoderation = true;
        SubmitResult sent = submit(upload(tg));
        assertThat(sent.bonus()).isNull();
        assertThat(service.publicPage(UuidUtil.toString(product.getId()), 0, 10).items()).isEmpty();

        moderation.publish(sent.review().id());

        assertThat(service.bonuses(tg)).singleElement().satisfies(b -> assertThat(b.percent()).isEqualTo(5));
        failsWith(ReviewError.PHOTOS_NOT_ACCEPTED,
                () -> service.addPhotos(tg, sent.review().id(), List.of(upload(tg))));
    }

    @Test
    void theAdminFindsReviewsWithPhotosAndDeletesAPhotoWithItsFile() {
        SubmitResult sent = submit(upload(tg), upload(tg));
        long id = sent.review().id();
        Photo bad = sent.review().photos().get(0);
        var query = new ReviewListing.Query("ALL", UuidUtil.toString(product.getId()), null, null, false, true, 0, 30);
        assertThat(listing.list(query).items()).singleElement().satisfies(r -> assertThat(r.photos()).hasSize(2));

        assertThat(moderation.removePhoto(id, bad.id()).photos()).hasSize(1);

        verify(files).delete(bad.key());
        assertThat(service.bonuses(tg).get(0).percent()).isEqualTo(5); // what was given stays
        failsWith(ReviewError.PHOTO_NOT_FOUND, () -> moderation.removePhoto(id, bad.id()));

        moderation.delete(id);
        verify(files).delete(sent.review().photos().get(1).key());
        assertThat(listing.list(query).items()).isEmpty();
    }

    @Test
    void onlyAbandonedPhotosAreSwept() {
        long taken = upload(tg);
        submit(taken);
        long abandoned = upload(tg);
        long fresh = upload(tg);
        jdbc.update("UPDATE review_photos SET created_at = now() - INTERVAL 2 DAY WHERE id IN (?, ?)", taken, abandoned);
        String takenKey = jdbc.queryForObject("SELECT object_key FROM review_photos WHERE id = ?", String.class, taken);

        assertThat(photos.deleteAbandoned(java.time.Instant.now().minus(ReviewPhotoCleanupJob.KEEP), 100)).isEqualTo(1);

        assertThat(jdbc.queryForList("SELECT id FROM review_photos WHERE user_id = ?", Long.class, tg))
                .containsExactlyInAnyOrder(taken, fresh);
        verify(files, never()).delete(eq(takenKey));
    }

    @Test
    void uploadsWithoutAReviewAreLimited() {
        for (int i = 0; i < com.maxsolch.shop.review.domain.ReviewPhoto.MAX_UNATTACHED; i++) {
            upload(tg);
        }
        failsWith(ReviewError.TOO_MANY_UPLOADS, () -> upload(tg));
    }
}
