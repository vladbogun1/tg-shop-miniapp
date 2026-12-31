package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.customer.domain.WebLoginConfirmed;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceInput;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkCreate;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkPatch;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyPointDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyReportDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdPointDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdReportDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdRowDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdSpendInput;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchOpen;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchUpdate;
import com.maxsolch.shop.marketing.app.AdLinks;
import com.maxsolch.shop.marketing.app.AdMoney;
import com.maxsolch.shop.marketing.app.AdOrders;
import com.maxsolch.shop.marketing.app.AdReport;
import com.maxsolch.shop.marketing.app.AdTouches;
import com.maxsolch.shop.marketing.domain.AdPlacement;
import com.maxsolch.shop.marketing.domain.AdTarget;
import com.maxsolch.shop.marketing.infra.MarketingProperties;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.order.app.OrderMerge;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The way of an ad click through the shop: visit, sign-in, order, merge, first payment, report. */
class AdAttributionIT extends AbstractMysqlIT {

    @Autowired
    AdLinks links;
    @Autowired
    AdTouches touches;
    @Autowired
    AdOrders adOrders;
    @Autowired
    AdReport report;
    @Autowired
    AdMoney money;
    @Autowired
    MarketingProperties props;
    @Autowired
    Checkout checkout;
    @Autowired
    OrderPayments payments;
    @Autowired
    OrderMerge merge;
    @Autowired
    DomainEvents events;
    @Autowired
    CacheManager caches;

    private long user;

    @BeforeEach
    void setUp() {
        user = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        props.getSite().setBaseUrl("https://shop.test/");
        props.getTelegram().setBotUsername("shop_bot");
        MarketingProperties.Tiktok tiktok = props.getMarketing().getTiktok();
        tiktok.setEnabled(true);
        tiktok.setPixelId("PIXEL");
        tiktok.setAccessToken("token");
        // Nothing listens there: the scheduled sender must never reach the real TikTok from a test.
        tiktok.setApiUrl("http://127.0.0.1:9/");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        props.getMarketing().getTiktok().setEnabled(false);
        jdbc.update("DELETE FROM marketing_outbox");
    }

    @Test
    void linkIsMarkedAndADoubleTapMakesOne() {
        admin(this::makeAndEditLinks);
    }

    private void makeAndEditLinks() {
        Product p = product(10_000, 1);
        AdLinkCreate form = new AdLinkCreate(UUID.randomUUID().toString(), " Мышь, ролик ", AdPlacement.TIKTOK_PROMOTE,
                AdTarget.PRODUCT, id(p), null, "ru");
        AdLinkDto link = links.create(form);

        assertThat(links.create(form).code()).isEqualTo(link.code());
        assertThat(link.name()).isEqualTo("Мышь, ролик");
        assertThat(link.url()).startsWith("https://shop.test/ru/product/" + p.getSlug() + "?utm_source=tiktok&utm_medium=paid&")
                .endsWith("&utm_content=" + link.code());
        AdLinkDto bot = links.create(new AdLinkCreate(null, "Пост", AdPlacement.TELEGRAM_POST, AdTarget.HOME, null, null, "uk"));
        assertThat(bot.url()).isEqualTo("https://t.me/shop_bot?startapp=ad_" + bot.code());
        assertThat(links.update(link.code(), new AdLinkPatch(null, true)).archived()).isTrue();
        assertThat(links.update(link.code(), new AdLinkPatch("Новое", null)).archived()).isTrue();
        assertThatThrownBy(() -> links.update("tiktok", new AdLinkPatch("x", null)))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> links.create(new AdLinkCreate(null, "x", AdPlacement.QR, AdTarget.PRODUCT, "нет", null, "uk")))
                .isInstanceOf(DomainException.BadRequest.class);
    }

    @Test
    void visitsAreCountedOnce() {
        AdLinkDto link = link();
        String click = "click-" + UUID.randomUUID();

        AdTouchDto first = open(link.code(), click, null);
        AdTouchDto sameClick = open(link.code(), click, null);
        AdTouchDto organic = open(link.code(), null, null);
        AdTouchDto reload = open(link.code(), null, organic.touchId());

        assertThat(first.events()).isTrue();
        assertThat(sameClick.touchId()).isEqualTo(first.touchId());
        assertThat(organic.touchId()).isNotEqualTo(first.touchId());
        assertThat(organic.events()).isFalse();
        assertThat(reload.touchId()).isEqualTo(organic.touchId());
        assertThat(row(link.code()).clicks()).isEqualTo(2);
        // No code of ours and no sign of TikTok: not an ad. A TikTok click without a code: the system link.
        assertThat(open("unknown1", null, null).touchId()).isNull();
        assertThat(linkOf(open("unknown1", "click-" + UUID.randomUUID(), null))).isEqualTo("tiktok");
        // The shop's own browser and bots learn where the link leads, but are not a visit.
        assertThat(touches.open(new AdTouchOpen(link.code(), null, null, "/", null, null), false, false).touchId()).isNull();
    }

    @Test
    void signInConfirmedInTheBotTiesTheVisitToTheOrder() {
        AdLinkDto link = link();
        AdTouchDto visit = open(link.code(), "click-" + UUID.randomUUID(), null);
        String login = UUID.randomUUID().toString();
        touches.update(visit.touchId(), new AdTouchUpdate(login, null, null, null, null, null));
        tx.executeWithoutResult(s -> events.publish(new WebLoginConfirmed(UuidUtil.toBytes(login), user)));

        Order order = order(user, product(10_000, 5));

        assertThat(markOf(order)).isEqualTo(link.code());
        assertThat(report.marks(List.of(UuidUtil.toString(order.getId())))).singleElement()
                .satisfies(m -> assertThat(m.name()).isEqualTo(link.name()));
        // Someone else signing in on the same phone does not take the visit over.
        long other = user + 1;
        as(other, () -> touches.update(visit.touchId(), new AdTouchUpdate(null, null, null, null, null, null)));
        assertThat(markOf(order(other, product(10_000, 5)))).isNull();
    }

    @Test
    void theLastClickOfSevenDaysWins() {
        AdLinkDto old = link();
        AdLinkDto fresh = link();
        AdTouchDto a = visitOf(old.code());
        AdTouchDto b = visitOf(fresh.code());
        jdbc.update("UPDATE ad_touches SET clicked_at = clicked_at - INTERVAL 2 DAY WHERE id = ?", UuidUtil.toBytes(a.touchId()));
        Product p = product(10_000, 9);
        assertThat(markOf(order(user, p))).isEqualTo(fresh.code());

        jdbc.update("UPDATE ad_touches SET clicked_at = NOW() - INTERVAL 8 DAY WHERE id IN (?, ?)",
                UuidUtil.toBytes(a.touchId()), UuidUtil.toBytes(b.touchId()));
        assertThat(markOf(order(user, p))).isNull();
    }

    @Test
    void aVisitTiedAfterTheOrderIsFoundByTheReconciliation() {
        AdLinkDto link = link();
        AdTouchDto visit = open(link.code(), "click-" + UUID.randomUUID(), null);
        Order order = order(user, product(10_000, 5));
        assertThat(markOf(order)).isNull();

        as(user, () -> touches.update(visit.touchId(), new AdTouchUpdate(null, null, null, null, null, null)));
        adOrders.reconcile(user);

        assertThat(markOf(order)).isEqualTo(link.code());
    }

    @Test
    void theFirstPaymentIsOnePurchaseWithTheFullTotal() {
        visitWithConsent(true);
        Order order = order(user, product(50_000, 5));
        assertThat(purchases()).isEmpty();

        payments.recordOnlinePayment(order.getId(), 10_000);
        payments.recordOnlinePayment(order.getId(), 40_000);
        adOrders.sync(order.getId());

        assertThat(purchases()).containsExactly("purchase:" + UuidUtil.toString(order.getId()));
        assertThat(jdbc.queryForObject("SELECT payload->>'$.valueMinor' FROM marketing_outbox WHERE event = 'PURCHASE'",
                Long.class)).isEqualTo(50_000);
    }

    @Test
    void afterARefusalNothingIsPrepared() {
        visitWithConsent(false);
        Order order = order(user, product(50_000, 5));
        payments.recordOnlinePayment(order.getId(), 50_000);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketing_outbox", Integer.class)).isZero();
        assertThat(markOf(order)).isNotNull();
    }

    @Test
    void aRefusalReachesEveryVisitOfTheCustomerEvenWhileTheSendingIsOff() {
        AdTouchDto first = visitWithConsent(true);
        Order order = order(user, product(50_000, 5));
        AdTouchDto second = visitWithConsent(true);

        props.getMarketing().getTiktok().setEnabled(false);
        touches.update(second.touchId(), new AdTouchUpdate(null, null, false, null, null, null));
        props.getMarketing().getTiktok().setEnabled(true);
        payments.recordOnlinePayment(order.getId(), 50_000);

        assertThat(jdbc.queryForList("SELECT consent FROM ad_touches WHERE id IN (?, ?)", String.class,
                UuidUtil.toBytes(first.touchId()), UuidUtil.toBytes(second.touchId()))).containsExactly("DENIED", "DENIED");
        assertThat(purchases()).isEmpty();
    }

    @Test
    void aVisitWithoutAnAnswerIsReported() {
        AdTouchDto visit = visitOf(link().code());
        touches.update(visit.touchId(), new AdTouchUpdate(null, null, null, "VIEW", id(product(10_000, 1)), null));
        Order order = order(user, product(50_000, 5));
        payments.recordOnlinePayment(order.getId(), 50_000);

        assertThat(purchases()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketing_outbox WHERE event = 'VIEW'", Integer.class)).isEqualTo(1);
        assertThat(consentOf(visit)).isNull();
    }

    @Test
    void aRefusalHoldsForTheNextVisits() {
        visitWithConsent(false);
        // Another phone, where nobody was asked: the refusal comes with the sign-in, by either way of it.
        AdTouchDto signedIn = visitOf(link().code());
        AdTouchDto byBot = open(link().code(), "click-" + UUID.randomUUID(), null);
        String login = UUID.randomUUID().toString();
        touches.update(byBot.touchId(), new AdTouchUpdate(login, null, null, null, null, null));
        tx.executeWithoutResult(s -> events.publish(new WebLoginConfirmed(UuidUtil.toBytes(login), user)));
        // A guest whose browser remembers the refusal.
        AdTouchDto guest = touches.open(new AdTouchOpen(link().code(), "click-" + UUID.randomUUID(), null, "/", null, true), false, true);

        assertThat(List.of(consentOf(signedIn), consentOf(byBot), consentOf(guest))).containsOnly("DENIED");
        touches.update(guest.touchId(), new AdTouchUpdate(null, true, null, "VIEW", id(product(10_000, 1)), null));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketing_outbox", Integer.class)).isZero();

        // Allowed again: every visit of the customer, and the next one has nothing to inherit.
        as(user, () -> touches.choose(new AdChoiceInput(false, List.of())));
        assertThat(List.of(consentOf(signedIn), consentOf(byBot))).containsOnly("GRANTED");
        assertThat(consentOf(visitOf(link().code()))).isNull();
    }

    @Test
    void aRefusalWithoutAnyVisitWaitsForTheFirstOne() {
        as(user, () -> assertThat(touches.choose(new AdChoiceInput(true, null)))
                .isEqualTo(new AdChoiceDto(true, true)));
        AdTouchDto visit = visitOf(link().code());
        payments.recordOnlinePayment(order(user, product(50_000, 5)).getId(), 50_000);

        assertThat(consentOf(visit)).isEqualTo("DENIED");
        assertThat(purchases()).isEmpty();
        as(user, () -> assertThat(touches.choose(new AdChoiceInput(null, null)).refused()).isTrue());
    }

    @Test
    void aGuestRefusalFollowsIntoTheAccountAndNobodyAllowsForAnother() {
        AdTouchDto old = visitOf(link().code());
        AdTouchDto guest = open(link().code(), "click-" + UUID.randomUUID(), null);
        touches.choose(new AdChoiceInput(true, List.of(guest.touchId(), "not-a-key")));
        as(user, () -> touches.update(guest.touchId(), new AdTouchUpdate(null, null, null, null, null, null)));
        assertThat(List.of(consentOf(old), consentOf(guest))).containsOnly("DENIED");

        touches.choose(new AdChoiceInput(false, List.of(guest.touchId())));
        as(user + 1, () -> touches.choose(new AdChoiceInput(false, List.of(guest.touchId()))));
        assertThat(consentOf(guest)).isEqualTo("DENIED");
    }

    @Test
    void anAllowFromAnotherDeviceOutlivesTheBrowserThatOnceRefused() {
        AdTouchDto first = visitWithConsent(false);
        as(user, () -> touches.choose(new AdChoiceInput(false, List.of())));
        // The first device again: it keeps only a copy of the old refusal, so it does not send it.
        AdTouchDto signedIn = visitOf(link().code());
        AdTouchDto guest = open(link().code(), "click-" + UUID.randomUUID(), null);
        as(user, () -> touches.update(guest.touchId(), new AdTouchUpdate(null, null, null, null, null, null)));
        payments.recordOnlinePayment(order(user, product(50_000, 5)).getId(), 50_000);

        assertThat(consentOf(first)).isEqualTo("GRANTED");
        assertThat(List.of(signedIn, guest)).allSatisfy(t -> assertThat(consentOf(t)).isNull());
        assertThat(purchases()).hasSize(1);
        as(user, () -> assertThat(touches.choose(new AdChoiceInput(null, null)).refused()).isFalse());
    }

    @Test
    void aSignedInRefusalTakesItsVisitSoThatALaterAllowCoversIt() {
        // The visit was recorded while the sign-in had lapsed; the refusal came with it renewed.
        AdTouchDto visit = open(link().code(), "click-" + UUID.randomUUID(), null);
        as(user, () -> touches.choose(new AdChoiceInput(true, List.of(visit.touchId()))));
        as(user, () -> touches.choose(new AdChoiceInput(false, List.of())));
        as(user, () -> touches.update(visit.touchId(), new AdTouchUpdate(null, null, null, null, null, null)));

        assertThat(consentOf(visit)).isEqualTo("GRANTED");
        as(user, () -> assertThat(touches.choose(new AdChoiceInput(null, null)).refused()).isFalse());
    }

    @Test
    void oneVisitCannotFillTheQueue() {
        AdTouchDto visit = visitWithConsent(true);
        byte[] id = UuidUtil.toBytes(visit.touchId());
        for (int i = 0; i < 60; i++) {
            jdbc.update("INSERT INTO marketing_outbox (dedupe_key, event, touch_id, payload, next_attempt_at, occurred_at) "
                    + "VALUES (?, 'VIEW', ?, '{}', NOW() + INTERVAL 1 DAY, NOW())", "it:" + i + ":" + visit.touchId(), id);
        }
        touches.update(visit.touchId(), new AdTouchUpdate(null, null, null, "VIEW", id(product(10_000, 1)), null));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketing_outbox WHERE touch_id = ?", Integer.class, id)).isEqualTo(60);
    }

    @Test
    void aMergedOrderPassesItsMarkOnAndIsNotASecondPurchase() {
        Product p = product(10_000, 9);
        Order target = order(user, p);
        AdTouchDto visit = visitWithConsent(true);
        // The order that is already there was placed before the click (seconds are what the columns keep).
        jdbc.update("DELETE FROM order_attribution WHERE order_id = ?", target.getId());
        jdbc.update("UPDATE orders SET created_at = created_at - INTERVAL 1 HOUR WHERE id = ?", target.getId());
        Order source = order(user, p);
        payments.markPaid(source.getId(), 10_000);
        assertThat(purchases()).hasSize(1);

        merge.merge(target.getId(), source.getId(), false, false, null, "it");

        assertThat(markOf(target)).isEqualTo(linkOf(visit));
        assertThat(purchases()).hasSize(1);
        assertThat(row(linkOf(visit)).orders()).isEqualTo(1);
    }

    @Test
    void moneyOfALink() {
        AdLinkDto link = link();
        visitOf(link.code());
        Order paid = order(user, product(50_000, 5));
        order(user, product(20_000, 5));
        payments.markPaid(paid.getId(), 50_000);
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        assertThat(moneyRow(link.code()).spendMinor()).isNull();

        admin(() -> money.put(link.code(), new AdSpendInput(today, "UAH", 1_000, null)));
        admin(() -> money.put(link.code(), new AdSpendInput(today, "USD", 1_050, new BigDecimal("44.80"))));

        AdMoneyDto row = moneyRow(link.code());
        assertThat(row.spendMinor()).isEqualTo(47_040);
        assertThat(row.spendDays()).isEqualTo(1);
        assertThat(row.revenueMinor()).isGreaterThanOrEqualTo(50_000);
        assertThat(row(link.code()).orders()).isEqualTo(2);
        assertThat(row(link.code()).sales()).isPositive();
        assertThat(money.report("7d", null, null).lastRate()).isEqualByComparingTo("44.80");
        assertThat(report.orders(link.code(), "7d", null, null)).hasSize(2);
        admin(() -> money.remove(link.code(), today));
        assertThat(moneyRow(link.code()).spendMinor()).isNull();
        assertThatThrownBy(() -> admin(() -> money.put(link.code(), new AdSpendInput(today.plusDays(1), "UAH", 1, null))))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> admin(() -> money.put(link.code(), new AdSpendInput(today, "USD", 1, null))))
                .isInstanceOf(DomainException.BadRequest.class);
    }

    @Test
    void theChartAddsUpToTheCardsAndStandsOnTheDayOfTheClick() {
        ZoneId kyiv = ZoneId.of("Europe/Kyiv");
        LocalDate today = LocalDate.now(kyiv);
        LocalDate clickDay = today.minusDays(2);
        AdLinkDto link = link();
        AdTouchDto visit = visitOf(link.code());
        // Half past midnight in Kyiv is still the day before in UTC.
        Timestamp click = Timestamp.from(clickDay.atTime(0, 30).atZone(kyiv).toInstant());
        AdReportDto before = freshReport("7d", null, null);
        jdbc.update("UPDATE ad_touches SET clicked_at = ? WHERE id = ?", click, UuidUtil.toBytes(visit.touchId()));
        Order order = order(user, product(50_000, 5));
        payments.markPaid(order.getId(), 50_000);
        admin(() -> money.put(link.code(), new AdSpendInput(clickDay, "UAH", 7_000, null)));

        AdReportDto week = freshReport("7d", null, null);
        AdMoneyReportDto cash = money.report("7d", null, null);

        assertThat(week.granularity()).isEqualTo("DAY");
        assertThat(week.series()).hasSize(7);
        assertThat(point(week, clickDay).clicks()).isEqualTo(point(before, clickDay).clicks() + 1);
        assertThat(point(week, clickDay).sales()).isEqualTo(point(before, clickDay).sales() + 1);
        assertThat(week.series().stream().mapToInt(AdPointDto::clicks).sum()).isEqualTo(week.rows().stream().mapToInt(AdRowDto::clicks).sum());
        assertThat(week.series().stream().mapToInt(AdPointDto::orders).sum()).isEqualTo(week.rows().stream().mapToInt(AdRowDto::orders).sum());
        assertThat(week.series().stream().mapToInt(AdPointDto::sales).sum()).isEqualTo(week.rows().stream().mapToInt(AdRowDto::sales).sum());
        assertMoneyAddsUp(cash);
        assertThat(cash.series()).filteredOn(p -> p.bucket().equals(clickDay.toString())).singleElement().satisfies(p -> {
            assertThat(p.spendMinor()).isGreaterThanOrEqualTo(7_000);
            assertThat(p.revenueMinor()).isGreaterThanOrEqualTo(50_000);
        });

        // One day: visits by the hour, money still by the day. A long period: weeks, spend included.
        assertThat(freshReport("custom", clickDay.toString(), clickDay.toString()).granularity()).isEqualTo("HOUR");
        AdMoneyReportDto day = money.report("custom", clickDay.toString(), clickDay.toString());
        assertThat(day.series()).singleElement().satisfies(p -> assertThat(p.bucket()).isEqualTo(clickDay.toString()));
        assertMoneyAddsUp(day);
        String from = today.minusDays(120).toString();
        assertThat(freshReport("custom", from, today.toString()).granularity()).isEqualTo("WEEK");
        AdMoneyReportDto weeks = money.report("custom", from, today.toString());
        assertThat(weeks.series()).hasSizeBetween(17, 19);
        assertMoneyAddsUp(weeks);
    }

    private static void assertMoneyAddsUp(AdMoneyReportDto r) {
        assertThat(r.series().stream().mapToLong(AdMoneyPointDto::revenueMinor).sum()).isEqualTo(r.rows().stream().mapToLong(AdMoneyDto::revenueMinor).sum());
        assertThat(r.series().stream().mapToLong(AdMoneyPointDto::profitMinor).sum()).isEqualTo(r.rows().stream().mapToLong(AdMoneyDto::profitMinor).sum());
        assertThat(r.series().stream().mapToLong(AdMoneyPointDto::spendMinor).sum()).isEqualTo(
                r.rows().stream().mapToLong(m -> m.spendMinor() == null ? 0 : m.spendMinor()).sum());
    }

    private static AdPointDto point(AdReportDto r, LocalDate day) {
        return r.series().stream().filter(p -> p.bucket().equals(day.toString())).findFirst().orElseThrow();
    }

    private AdReportDto freshReport(String token, String from, String to) {
        forgetFacts();
        return report.report(token, from, to);
    }

    private AdLinkDto link() {
        AdLinkDto[] out = new AdLinkDto[1];
        admin(() -> out[0] = links.create(new AdLinkCreate(null, "IT ссылка", AdPlacement.TIKTOK_PROMOTE, AdTarget.HOME,
                null, null, "uk")));
        return out[0];
    }

    private AdTouchDto open(String code, String ttclid, String previous) {
        return touches.open(new AdTouchOpen(code, ttclid, null, "/?a=b", previous, null), false, true);
    }

    /** A click of the signed-in customer. */
    private AdTouchDto visitOf(String code) {
        AdTouchDto[] out = new AdTouchDto[1];
        as(user, () -> out[0] = open(code, "click-" + UUID.randomUUID(), null));
        return out[0];
    }

    private String consentOf(AdTouchDto visit) {
        return jdbc.queryForObject("SELECT consent FROM ad_touches WHERE id = ?", String.class, UuidUtil.toBytes(visit.touchId()));
    }

    private AdTouchDto visitWithConsent(boolean yes) {
        AdTouchDto visit = visitOf(link().code());
        as(user, () -> touches.choose(new AdChoiceInput(!yes, List.of(visit.touchId()))));
        return visit;
    }

    private Order order(long userId, Product p) {
        jdbc.update("INSERT IGNORE INTO users (telegram_user_id, username) VALUES (?, 'it_ads')", userId);
        return checkout.createOrder(new CreateOrderCommand(userId, userId, "it_ads",
                List.of(new CreateOrderCommand.Line(id(p), null, 1)), "IT Покупатель", "+380674440777", null, null, "PICKUP",
                null, null, null, null, paymentOptionId));
    }

    private static void as(long userId, Runnable work) {
        as(userId, Role.CUSTOMER, work);
    }

    private static void admin(Runnable work) {
        as(9_398, Role.ADMIN, work);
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

    private String markOf(Order order) {
        return jdbc.queryForList("SELECT l.code FROM order_attribution a JOIN ad_links l ON l.id = a.link_id WHERE a.order_id = ?",
                String.class, order.getId()).stream().findFirst().orElse(null);
    }

    private String linkOf(AdTouchDto visit) {
        return jdbc.queryForObject("SELECT l.code FROM ad_touches t JOIN ad_links l ON l.id = t.link_id WHERE t.id = ?",
                String.class, UuidUtil.toBytes(visit.touchId()));
    }

    private List<String> purchases() {
        return jdbc.queryForList("SELECT dedupe_key FROM marketing_outbox WHERE event = 'PURCHASE'", String.class);
    }

    /** The order facts are remembered for 15 seconds (the metrics share them): a test must not read the previous one's. */
    private void forgetFacts() {
        caches.getCache("metricsFacts").clear();
    }

    private AdRowDto row(String code) {
        forgetFacts();
        return report.report("7d", null, null).rows().stream().filter(r -> r.code().equals(code)).findFirst().orElseThrow();
    }

    private AdMoneyDto moneyRow(String code) {
        forgetFacts();
        return money.report("7d", null, null).rows().stream().filter(r -> r.code().equals(code)).findFirst().orElseThrow();
    }
}
