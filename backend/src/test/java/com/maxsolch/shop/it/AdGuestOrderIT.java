package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkCreate;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdRowDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchOpen;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchUpdate;
import com.maxsolch.shop.marketing.app.AdLinks;
import com.maxsolch.shop.marketing.app.AdOrders;
import com.maxsolch.shop.marketing.app.AdReport;
import com.maxsolch.shop.marketing.app.AdTouches;
import com.maxsolch.shop.marketing.domain.AdPlacement;
import com.maxsolch.shop.marketing.domain.AdTarget;
import com.maxsolch.shop.marketing.infra.MarketingProperties;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderSource;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/** An order placed without signing in belongs to the ad visit of the browser that placed it. */
class AdGuestOrderIT extends AbstractMysqlIT {

    @Autowired
    AdLinks links;
    @Autowired
    AdTouches touches;
    @Autowired
    AdOrders adOrders;
    @Autowired
    AdReport report;
    @Autowired
    MarketingProperties props;
    @Autowired
    Checkout checkout;
    @Autowired
    OrderPayments payments;
    @Autowired
    OrderRepository orders;
    @Autowired
    CacheManager caches;
    @Autowired
    ApplicationContext context;

    private AdLinkDto link;
    private String visit;

    @BeforeEach
    void setUp() {
        MarketingProperties.Tiktok tiktok = props.getMarketing().getTiktok();
        tiktok.setEnabled(true);
        tiktok.setPixelId("PIXEL");
        tiktok.setAccessToken("token");
        // Nothing listens there: the scheduled sender must never reach the real TikTok from a test.
        tiktok.setApiUrl("http://127.0.0.1:9/");
        link = link();
        visit = visitOf(link);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        props.getMarketing().getTiktok().setEnabled(false);
        jdbc.update("DELETE FROM marketing_outbox");
    }

    @Test
    void theOrderIsInTheReportAndItsPrepaymentIsAPurchaseWithTheFullTotal() {
        Order order = guestOrder();
        placed(visit, order);
        assertThat(markOf(order)).isEqualTo(link.code());
        assertThat(purchases(order)).isZero();

        payments.recordOnlinePayment(order.getId(), 10_000);
        payments.recordOnlinePayment(order.getId(), 40_000);

        assertThat(purchases(order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payload->>'$.valueMinor' FROM marketing_outbox WHERE dedupe_key = ?",
                Long.class, key(order))).isEqualTo(50_000);
        caches.getCache("metricsFacts").clear();
        AdRowDto row = report.report("7d", null, null).rows().stream().filter(r -> r.code().equals(link.code()))
                .findFirst().orElseThrow();
        assertThat(row.orders()).isEqualTo(1);
        assertThat(row.sales()).isEqualTo(1);
    }

    @Test
    void theMessageOfTheBrowserMayComeAfterThePayment() {
        Order order = guestOrder();
        payments.recordOnlinePayment(order.getId(), 10_000);
        assertThat(purchases(order)).isZero();

        placed(visit, order);
        placed(visit, order);

        assertThat(purchases(order)).isEqualTo(1);
    }

    @Test
    void aRefusalInTheSameMessageKeepsThePurchaseFromTikTokButNotFromTheReport() {
        Order order = guestOrder();
        payments.recordOnlinePayment(order.getId(), 10_000);

        touches.update(visit, new AdTouchUpdate(null, null, false, null, null, id(order)));

        assertThat(markOf(order)).isEqualTo(link.code());
        assertThat(purchases(order)).isZero();
    }

    @Test
    void theFirstVisitStays() {
        Order order = guestOrder();
        placed(visit, order);
        placed(visitOf(link()), order);

        assertThat(markOf(order)).isEqualTo(link.code());
    }

    @Test
    void aVisitThatCannotHaveBroughtTheOrderIsIgnored() {
        Order order = guestOrder();
        jdbc.update("UPDATE ad_touches SET clicked_at = NOW() + INTERVAL 1 HOUR WHERE id = ?", UuidUtil.toBytes(visit));
        placed(visit, order);
        jdbc.update("UPDATE ad_touches SET clicked_at = NOW() - INTERVAL 8 DAY WHERE id = ?", UuidUtil.toBytes(visit));
        placed(visit, order);
        assertThat(markOf(order)).isNull();

        jdbc.update("UPDATE ad_touches SET clicked_at = NOW() - INTERVAL 1 MINUTE WHERE id = ?", UuidUtil.toBytes(visit));
        touches.update(visit, new AdTouchUpdate(null, null, null, null, null, "not-a-key"));
        touches.update(visit, new AdTouchUpdate(null, null, null, null, null, UUID.randomUUID().toString()));
        assertThat(markOf(order)).isNull();
    }

    @Test
    void theOrderOfASignedInCustomerIsFoundByTheirOwnVisitsOnly() {
        long user = customer();
        Order order = checkout.createOrder(command(user));

        placed(visit, order);

        assertThat(markOf(order)).isNull();
    }

    /**
     * Past the ShedLock proxy: the schedule runs in tests too, and for 30 seconds after its tick (every 10 minutes)
     * the lock is taken and a call through the proxy is silently skipped.
     */
    private void reconcile() {
        Object jobs = AopTestUtils.getTargetObject(context.getBean("marketingJobs"));
        ReflectionTestUtils.invokeMethod(jobs, "reconcile");
    }

    @Test
    void theReconciliationFindsAPaymentWhoseEventWasLost() {
        Order order = guestOrder();
        placed(visit, order);
        payments.recordOnlinePayment(order.getId(), 10_000);
        jdbc.update("DELETE FROM marketing_outbox");

        reconcile();

        assertThat(purchases(order)).isEqualTo(1);
    }

    @Test
    void theMarkGoesWithTheOrderIntoTheAccount() {
        Order order = guestOrder();
        placed(visit, order);
        long user = customer();
        String other = visitOf(link());
        as(user, Role.CUSTOMER, () -> touches.update(other, new AdTouchUpdate(null, null, null, null, null, null)));
        tx.executeWithoutResult(s -> {
            Order o = orders.findById(order.getId()).orElseThrow();
            o.moveToAccount(user, "it_ads");
            orders.save(o);
        });

        adOrders.reconcile(user);
        payments.recordOnlinePayment(order.getId(), 10_000);

        assertThat(markOf(order)).isEqualTo(link.code());
        assertThat(purchases(order)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private void placed(String touchId, Order order) {
        touches.update(touchId, new AdTouchUpdate(null, null, null, null, null, id(order)));
    }

    /** As {@code GuestCheckout} places it, without its limits and letters. */
    private Order guestOrder() {
        CreateOrderCommand command = command(null);
        return tx.execute(s -> {
            Order order = checkout.createOrder(command);
            order.placeAsGuest("uk");
            return orders.save(order);
        });
    }

    private CreateOrderCommand command(Long user) {
        Product p = product(50_000, 5);
        return new CreateOrderCommand(user, user, null, List.of(new CreateOrderCommand.Line(id(p), null, 1)),
                "IT Гість", "+380674440778", null, null, "PICKUP", null, null, null, null, paymentOptionId,
                OrderSource.WEB, "NONE", null);
    }

    private long customer() {
        long id = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO users (telegram_user_id, username) VALUES (?, 'it_ads')", id);
        return id;
    }

    private AdLinkDto link() {
        AdLinkDto[] out = new AdLinkDto[1];
        as(9_398, Role.ADMIN, () -> out[0] = links.create(new AdLinkCreate(null, "IT гість", AdPlacement.TIKTOK_PROMOTE,
                AdTarget.HOME, null, null, "uk")));
        return out[0];
    }

    private String visitOf(AdLinkDto from) {
        return touches.open(new AdTouchOpen(from.code(), "click-" + UUID.randomUUID(), null, "/", null, null), false, true)
                .touchId();
    }

    private static void as(long userId, Role role, Runnable work) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthPrincipal(userId, role), null, List.of()));
        try {
            work.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String id(Order order) {
        return UuidUtil.toString(order.getId());
    }

    private static String key(Order order) {
        return "purchase:" + id(order);
    }

    private int purchases(Order order) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM marketing_outbox WHERE dedupe_key = ?", Integer.class, key(order));
    }

    private String markOf(Order order) {
        return jdbc.queryForList("SELECT l.code FROM order_attribution a JOIN ad_links l ON l.id = a.link_id WHERE a.order_id = ?",
                String.class, order.getId()).stream().findFirst().orElse(null);
    }
}
