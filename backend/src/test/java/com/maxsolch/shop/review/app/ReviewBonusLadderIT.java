package com.maxsolch.shop.review.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.media.app.CustomerPhotos;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffer;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/** An order of several products: one code, whose ceiling grows with each product reviewed with a photo. */
class ReviewBonusLadderIT extends AbstractMysqlIT {

    private static final String TEXT = "Отличная вещь, рекомендую";
    private static long nextTg = 9_600_000_000_000L + (System.nanoTime() % 1_000_000) * 1000;

    @Autowired
    Checkout checkout;
    @Autowired
    ReviewService service;
    @Autowired
    ReviewModeration moderation;
    @Autowired
    ReviewPhotos photos;
    @MockitoBean
    ReviewNotifier notifier;
    @MockitoBean
    CustomerPhotos files;
    @MockitoSpyBean
    SettingsService settings;

    private boolean premoderation;
    private long tg;
    private byte[] order;
    private List<Long> lines;

    @BeforeEach
    void deliveredOrderOfFourProducts() {
        premoderation = false;
        doAnswer(i -> premoderation).when(settings).get(eq(ReviewSettings.REVIEWS_PREMODERATION), anyBoolean());
        when(files.storeForReview(any())).thenAnswer(i -> "products/reviews/" + UUID.randomUUID() + "/photo.webp");
        newOrder();
    }

    private void newOrder() {
        tg = nextTg++;
        jdbc.update("INSERT INTO users (telegram_user_id, username, first_name, created_at, last_seen_at, is_premium, "
                + "bot_blocked) VALUES (?, ?, 'IT', now(), now(), false, false)", tg, "bl_" + tg);
        List<CreateOrderCommand.Line> wanted = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Product p = product(10_000, 5);
            wanted.add(new CreateOrderCommand.Line(UuidUtil.toString(p.getId()), null, 1));
        }
        order = checkout.createOrder(new CreateOrderCommand(null, tg, "it_user", wanted, "IT Покупатель",
                "+380992" + (tg % 1_000_000), null, null, "PICKUP", null, null, null, null, paymentOptionId)).getId();
        jdbc.update("UPDATE orders SET status = 'DELIVERED', delivered_at = now(), user_id = ? WHERE id = ?", tg, order);
        lines = jdbc.queryForList("SELECT id FROM order_items WHERE order_id = ? ORDER BY id", Long.class, order);
    }

    private SubmitResult withPhoto(int line) {
        return service.submit(tg, new SubmitRequest(lines.get(line), 5, TEXT, List.of(photos.upload(tg, null).id())));
    }

    private SubmitResult textOnly(int line) {
        return service.submit(tg, new SubmitRequest(lines.get(line), 5, TEXT, List.of()));
    }

    private BonusOffers promised() {
        return service.pendingLines(tg, null).get(0).offers();
    }

    private long ceiling() {
        return jdbc.queryForObject("SELECT max_discount_minor FROM promo_codes WHERE source_order_id = ?", Long.class,
                (Object) order);
    }

    @Test
    void theSameCodeGrowsWithEachProductAndThePromiseIsWhatIsThenGiven() {
        String code = withPhoto(0).bonus().code();
        assertThat(ceiling()).isEqualTo(10_000);

        assertThat(promised()).isEqualTo(new BonusOffers(new BonusOffer(5, 15_000), null));
        assertThat(withPhoto(1).bonus()).satisfies(b -> {
            assertThat(b.code()).isEqualTo(code);
            assertThat(b.percent()).isEqualTo(5);
            assertThat(b.maxDiscountMinor()).isEqualTo(15_000);
        });

        assertThat(promised().withPhoto().maxDiscountMinor()).isEqualTo(20_000);
        assertThat(withPhoto(2).bonus().maxDiscountMinor()).isEqualTo(20_000);

        assertThat(promised()).isEqualTo(new BonusOffers(null, null));
        assertThat(withPhoto(3).bonus()).isNull();
    }

    @Test
    void aProductSentBackDoesNotRaiseTheCeilingAndPromisesNothing() {
        SubmitResult returned = textOnly(0);
        jdbc.update("UPDATE order_items SET returned_qty = quantity WHERE id = ?", lines.get(0));

        assertThat(service.myReviews(tg).get(0).photoOffer()).isNull();
        assertThat(service.addPhotos(tg, returned.review().id(), List.of(photos.upload(tg, null).id())).bonus()).isNull();
        assertThat(ceiling()).isEqualTo(4_000);

        assertThat(withPhoto(1).bonus().maxDiscountMinor()).isEqualTo(10_000);
    }

    @Test
    void afterTheWholeOrderIsSentBackAPhotoGivesNothing() {
        SubmitResult review = textOnly(0);
        jdbc.update("UPDATE orders SET status = 'REJECTED' WHERE id = ?", (Object) order);

        assertThat(service.addPhotos(tg, review.review().id(), List.of(photos.upload(tg, null).id())).bonus()).isNull();
        assertThat(ceiling()).isEqualTo(4_000);
    }

    @Test
    void textsDoNotRaiseTheCeilingUntilTheyGetAPhoto() {
        SubmitResult first = textOnly(0);
        assertThat(first.bonus().maxDiscountMinor()).isEqualTo(4_000);
        assertThat(textOnly(1).bonus()).isNull();
        assertThat(withPhoto(2).bonus().maxDiscountMinor()).isEqualTo(10_000);

        assertThat(service.addPhotos(tg, first.review().id(), List.of(photos.upload(tg, null).id())).bonus()
                .maxDiscountMinor()).isEqualTo(15_000);
    }

    @Test
    void reviewsOnModerationCountOnlyWhenPublished() {
        premoderation = true;
        long first = withPhoto(0).review().id();
        long second = withPhoto(1).review().id();

        moderation.publish(first);
        assertThat(ceiling()).isEqualTo(10_000);
        moderation.publish(second);
        assertThat(ceiling()).isEqualTo(15_000);
        moderation.hide(second);
        moderation.publish(second);
        assertThat(ceiling()).isEqualTo(15_000);
    }

    /** All products sent at the same moment: every one is counted, nobody loses to a deadlock. */
    @Test
    void reviewsOfOneOrderSentTogetherAreAllCounted() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            for (int round = 0; round < 8; round++) {
                newOrder();
                CyclicBarrier together = new CyclicBarrier(3);
                List<Callable<SubmitResult>> sends = new ArrayList<>();
                for (int i = 0; i < 3; i++) {
                    int line = i;
                    sends.add(() -> {
                        together.await();
                        return withPhoto(line);
                    });
                }
                for (Future<SubmitResult> sent : pool.invokeAll(sends)) {
                    sent.get();
                }
                assertThat(ceiling()).isEqualTo(20_000);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
