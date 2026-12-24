package com.maxsolch.shop.review.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.media.app.CustomerPhotos;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.review.app.OrderReviewing.Sent;
import com.maxsolch.shop.review.app.ReviewDtos.OrderBonus;
import com.maxsolch.shop.review.app.ReviewDtos.OrderReviews;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.domain.ReviewEvents.BonusGrown;
import com.maxsolch.shop.review.domain.ReviewEvents.BonusIssued;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Reviews of a whole order sent together: all or none, one code, one message, and what the page is told. */
class OrderReviewingIT extends AbstractMysqlIT {

    private static final String TEXT = "Отличная вещь, рекомендую";
    private static long nextTg = 9_700_000_000_000L + (System.nanoTime() % 1_000_000) * 1000;

    /** A delivered order: whose, which, and its lines in the order of {@code products}. */
    private record Delivered(long tg, String id, List<Long> lines) {
    }

    @Autowired
    Checkout checkout;
    @Autowired
    OrderReviewing reviewing;
    @Autowired
    ReviewPhotos photos;
    @MockitoBean
    ReviewNotifier notifier;
    @MockitoBean
    CustomerPhotos files;
    @MockitoSpyBean
    SettingsService settings;

    private boolean premoderation;
    private List<String> products;

    @BeforeEach
    void fourProducts() {
        premoderation = false;
        doAnswer(i -> premoderation).when(settings).get(eq(ReviewSettings.REVIEWS_PREMODERATION), anyBoolean());
        when(files.storeForReview(any())).thenAnswer(i -> "products/reviews/" + UUID.randomUUID() + "/photo.webp");
        products = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Product p = product(10_000, 500);
            products.add(UuidUtil.toString(p.getId()));
        }
    }

    private Delivered delivered() {
        long tg = nextTg++;
        jdbc.update("INSERT INTO users (telegram_user_id, username, first_name, created_at, last_seen_at, is_premium, "
                + "bot_blocked) VALUES (?, ?, 'IT', now(), now(), false, false)", tg, "or_" + tg);
        byte[] order = checkout.createOrder(new CreateOrderCommand(null, tg, "it_user",
                products.stream().map(p -> new CreateOrderCommand.Line(p, null, 1)).toList(), "IT Покупатель",
                "+380992" + (tg % 1_000_000), null, null, "PICKUP", null, null, null, null, paymentOptionId)).getId();
        jdbc.update("UPDATE orders SET status = 'DELIVERED', delivered_at = now(), user_id = ? WHERE id = ?", tg, order);
        List<Long> lines = products.stream().map(p -> jdbc.queryForObject(
                "SELECT id FROM order_items WHERE order_id = ? AND product_id = ?", Long.class, order, UuidUtil.toBytes(p)))
                .toList();
        return new Delivered(tg, UuidUtil.toString(order), lines);
    }

    private SubmitRequest text(Delivered o, int line) {
        return new SubmitRequest(o.lines().get(line), 5, TEXT, List.of());
    }

    private SubmitRequest withPhoto(Delivered o, int line) {
        return new SubmitRequest(o.lines().get(line), 5, TEXT, List.of(photos.upload(o.tg(), null).id()));
    }

    private Sent send(Delivered o, SubmitRequest... items) {
        return reviewing.submit(o.tg(), o.id(), List.of(items));
    }

    private int reviewsOf(Delivered o) {
        return jdbc.queryForObject("SELECT count(*) FROM product_reviews WHERE order_id = ?", Integer.class,
                (Object) UuidUtil.toBytes(o.id()));
    }

    @Test
    void thePageKnowsTheSizesBeforeAnythingIsSent() {
        Delivered o = delivered();
        OrderReviews open = reviewing.open(o.tg(), o.id()).get(0);
        assertThat(open.lines()).hasSize(4).allSatisfy(l -> assertThat(l.review()).isNull());
        assertThat(open.bonus().code()).isNull();
        assertThat(open.bonus().reached()).isZero();
        assertThat(open.bonus().steps()).extracting(s -> s.photoReviews(), s -> s.offer().percent(),
                        s -> s.offer().maxDiscountMinor())
                .containsExactly(tuple(0, 2, 4_000L),
                        tuple(1, 5, 10_000L),
                        tuple(2, 5, 15_000L),
                        tuple(3, 5, 20_000L));
    }

    @Test
    void threeProductsWithPhotosGiveOneCodeAtOnceAndOneMessage() {
        Delivered o = delivered();
        Sent sent = send(o, withPhoto(o, 2), withPhoto(o, 0), withPhoto(o, 1));

        assertThat(sent.reviews()).hasSize(3);
        assertThat(sent.earned().maxDiscountMinor()).isEqualTo(20_000);
        assertThat(sent.order().bonus().code().code()).isEqualTo(sent.earned().code());
        assertThat(sent.order().bonus().reached()).isEqualTo(4);
        assertThat(sent.order().lines()).filteredOn(l -> l.review() == null).hasSize(1);
        verify(notifier, timeout(3000).times(1)).on(any(BonusIssued.class));
        verify(notifier, never()).on(any(BonusGrown.class));
    }

    @Test
    void oneBadReviewSavesNoneOfThem() {
        Delivered o = delivered();
        SubmitRequest tooShort = new SubmitRequest(o.lines().get(3), 5, "мало", List.of());
        assertThatThrownBy(() -> send(o, withPhoto(o, 0), withPhoto(o, 1), tooShort))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThat(reviewsOf(o)).isZero();
        assertThat(reviewing.open(o.tg(), o.id()).get(0).bonus().code()).isNull();
        verify(notifier, never()).on(any(BonusIssued.class));
    }

    @Test
    void aPhotoForAnEarlierTextGoesWithNewReviewsAndTheCodeGrowsOnce() {
        Delivered o = delivered();
        Sent first = send(o, text(o, 0));
        assertThat(first.order().bonus().reached()).isEqualTo(1);

        Sent second = send(o, new SubmitRequest(o.lines().get(0), null, null, List.of(photos.upload(o.tg(), null).id())),
                withPhoto(o, 1), withPhoto(o, 2));
        assertThat(second.earned().code()).isEqualTo(first.earned().code());
        assertThat(second.earned().maxDiscountMinor()).isEqualTo(20_000);
        assertThat(reviewsOf(o)).isEqualTo(3);
        verify(notifier, timeout(3000).times(1)).on(any(BonusGrown.class));
    }

    @Test
    void aSpentCodePromisesNothingMore() {
        Delivered o = delivered();
        send(o, text(o, 0));
        jdbc.update("UPDATE promo_codes SET uses_count = 1 WHERE source_order_id = ?", (Object) UuidUtil.toBytes(o.id()));
        OrderBonus bonus = reviewing.open(o.tg(), o.id()).get(0).bonus();
        assertThat(bonus.code().state()).isEqualTo("USED");
        assertThat(bonus.steps()).isEmpty();
    }

    @Test
    void onModerationTheReviewsAreKeptButTheCodeWaits() {
        premoderation = true;
        Delivered o = delivered();
        Sent sent = send(o, withPhoto(o, 0), withPhoto(o, 1));
        assertThat(sent.earned()).isNull();
        assertThat(sent.order().bonus().code()).isNull();
        assertThat(sent.order().bonus().steps()).hasSize(4);
        assertThat(sent.order().lines().stream().filter(l -> l.review() != null))
                .allSatisfy(l -> assertThat(l.review().status()).isEqualTo("PENDING"));
    }

    @Test
    void anotherCustomersOrderIsRefused() {
        Delivered mine = delivered();
        Delivered other = delivered();
        assertThatThrownBy(() -> reviewing.submit(mine.tg(), other.id(), List.of(text(other, 0))))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> reviewing.submit(mine.tg(), mine.id(), List.of(text(other, 0))))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThat(reviewing.open(mine.tg(), other.id())).isEmpty();
    }

    /** The rating of the same products changes from several orders at once: the product rows must not deadlock. */
    @Test
    void customersReviewingTheSameProductsTogetherDoNotBlockEachOther() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 6; round++) {
                CyclicBarrier together = new CyclicBarrier(4);
                List<Callable<Sent>> sends = new ArrayList<>();
                for (int c = 0; c < 4; c++) {
                    Delivered o = delivered();
                    List<SubmitRequest> items = new ArrayList<>(
                            List.of(withPhoto(o, 0), withPhoto(o, 1), withPhoto(o, 2), withPhoto(o, 3)));
                    if (c % 2 == 1) {
                        Collections.reverse(items);
                    }
                    sends.add(() -> {
                        together.await();
                        return reviewing.submit(o.tg(), o.id(), items);
                    });
                }
                for (Future<Sent> sent : pool.invokeAll(sends)) {
                    assertThat(sent.get().earned().maxDiscountMinor()).isEqualTo(20_000);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
