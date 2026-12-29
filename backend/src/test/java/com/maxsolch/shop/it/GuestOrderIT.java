package com.maxsolch.shop.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.GuestLinks;
import com.maxsolch.shop.order.app.GuestSettings;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.platform.security.JwtService;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.settings.app.SettingsService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Ordering without signing in, through the real HTTP chain: who opens what, the limits, the letters. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"app.mail.host=127.0.0.1", "app.mail.port=1", "app.mail.tls=false",
        "app.mail.username=shop@example.test", "app.mail.password=it-only",
        "app.site.base-url=https://site.example.test"})
class GuestOrderIT extends AbstractMysqlIT {

    private static final String BASE = "/api/guest/orders";

    @MockitoBean
    com.maxsolch.shop.payment.domain.MonobankConnections banks;
    private final MonobankGateway monobank = org.mockito.Mockito.mock(MonobankGateway.class);
    /** The directory of branches is Nova Poshta's: the tests do not fill it. */
    @MockitoBean
    com.maxsolch.shop.order.app.DeliveryAddressCheck addressCheck;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.maxsolch.shop.mail.infra.SmtpClient smtp;
    @Autowired
    MockMvc mvc;
    @Autowired
    SettingsService settings;
    @Autowired
    OrderGuestRepository guests;
    @Autowired
    OrderRepository orders;
    @Autowired
    GuestLinks links;
    @Autowired
    com.maxsolch.shop.mail.app.Mailer mailer;
    @Autowired
    com.maxsolch.shop.translation.app.TranslationService translations;
    @Autowired
    JwtService jwt;
    @Autowired
    com.maxsolch.shop.order.app.OrderPayments payments;
    @Autowired
    com.maxsolch.shop.order.app.OrderLifecycle lifecycle;
    @Autowired
    com.maxsolch.shop.order.app.OrderCustomerChannel channel;
    @Autowired
    com.maxsolch.shop.platform.config.AllowedOrigins origins;

    private final ObjectMapper json = new ObjectMapper();
    private Product product;

    record Shop(String id, Cookie cookie) {
    }

    @BeforeEach
    void open() {
        when(monobank.isEnabled()).thenReturn(true);
        when(banks.serverToken()).thenReturn("token-of-the-server");
        when(banks.api(org.mockito.ArgumentMatchers.any())).thenReturn(monobank);
        when(addressCheck.check(org.mockito.ArgumentMatchers.any())).thenReturn(
                new com.maxsolch.shop.order.app.DeliveryAddressCheck.Resolved(NpServiceType.WAREHOUSE, "Відділення 1"));
        settings.update(Map.of(GuestSettings.GUEST_ENABLED, true));
        // The cap of unpaid guest orders is one for the whole shop: the other tests' orders do not count.
        jdbc.update("update orders set archived_at = now() where guest_locale is not null");
        product = product(10_000, 50);
    }

    @AfterEach
    void close() {
        settings.update(Map.of(GuestSettings.GUEST_ENABLED, false));
    }

    // ------------------------------------------------------------------ requests

    private MockHttpServletResponse call(HttpMethod method, String path, String body, String key, Cookie... cookies)
            throws Exception {
        MockHttpServletRequestBuilder rb = MockMvcRequestBuilders.request(method, path)
                .header("Accept-Language", "uk").header("Origin", "https://site.example.test");
        if (key != null) {
            rb.header("Idempotency-Key", key);
        }
        if (cookies.length > 0) {
            rb.cookie(cookies);
        }
        if (body != null) {
            rb.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        String ip = "10." + ThreadLocalRandom.current().nextInt(250) + "." + ThreadLocalRandom.current().nextInt(250) + ".7";
        rb.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        MockHttpServletResponse res = mvc.perform(rb).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        return res;
    }

    private String body(String email, String phone, int qty) {
        return body(email, phone, qty, paymentOptionId);
    }

    private String body(String email, String phone, int qty, String payBy) {
        return """
                {"email":"%s","locale":"uk","order":{"items":[{"productId":"%s","quantity":%d}],
                "customerName":"Тест Гість","recipientLastName":"Гість","recipientFirstName":"Тест","phone":"%s",
                "deliveryMethod":"NOVA_POSHTA","npCityRef":"8d5a980d-391c-11dd-90d9-001a92567626","npCityName":"Київ",
                "npWarehouseRef":"1ec09d88-e1c2-11e3-8c4a-0050568002cf","npWarehouseName":"Відділення 1",
                "npServiceType":"WAREHOUSE","paymentOptionId":"%s"}}"""
                .formatted(email, id(product), qty, phone, payBy);
    }

    private static String phone() {
        return "+38067" + (1_000_000 + ThreadLocalRandom.current().nextInt(8_999_999));
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private Shop placed(MockHttpServletResponse res) throws Exception {
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(200);
        return new Shop(json.readTree(res.getContentAsString()).get("orderId").asText(), res.getCookie("guest_order"));
    }

    private Shop place(String phone) throws Exception {
        return placed(call(HttpMethod.POST, BASE, body("buyer@example.test", phone, 1), key()));
    }

    private static String code(MockHttpServletResponse res, ObjectMapper json) throws Exception {
        JsonNode n = json.readTree(res.getContentAsString());
        return res.getStatus() + " " + n.path("code").asText();
    }

    private String token(String orderId) {
        byte[] id = UuidUtil.toBytes(orderId);
        Order order = orders.findById(id).orElseThrow();
        OrderGuest guest = guests.findById(id).orElseThrow();
        return links.url(order, guest).split("#")[1];
    }

    private int letters(String orderId, String status) {
        return jdbc.queryForObject("select count(*) from mail_outbox where ref_id = ? and status = ?", Integer.class,
                UuidUtil.toBytes(orderId), status);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void theBrowserOfTheCheckoutOpensItsOrderAndNoOther() throws Exception {
        Shop a = place(phone());
        Shop b = place(phone());

        assertThat(a.cookie().isHttpOnly()).isTrue();
        assertThat(a.cookie().getPath()).isEqualTo(BASE + "/" + a.id());
        MockHttpServletResponse own = call(HttpMethod.GET, BASE + "/" + a.id(), null, null, a.cookie());
        assertThat(own.getStatus()).as(own.getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(own.getContentAsString()).path("admin").isNull()).isTrue();
        for (String path : List.of("", "/contact", "/messages", "/receipts")) {
            assertThat(code(call(HttpMethod.GET, BASE + "/" + b.id() + path, null, null, a.cookie()), json))
                    .isEqualTo("403 GUEST_SESSION_REQUIRED");
            assertThat(code(call(HttpMethod.GET, BASE + "/" + a.id() + path, null, null), json))
                    .isEqualTo("403 GUEST_SESSION_REQUIRED");
        }
        assertThat(code(call(HttpMethod.GET, BASE + "/" + UUID.randomUUID(), null, null, a.cookie()), json))
                .as("an unknown order looks the same").isEqualTo("403 GUEST_SESSION_REQUIRED");
        assertThat(code(call(HttpMethod.POST, BASE + "/" + b.id() + "/payment", "{}", null, a.cookie()), json))
                .isEqualTo("403 GUEST_SESSION_REQUIRED");
    }

    @Test
    void theOrderIsHeldForAnHourWithoutAnyAccount() throws Exception {
        String id = place(phone()).id();
        Order o = orders.findById(UuidUtil.toBytes(id)).orElseThrow();
        assertThat(o.getUserId()).isNull();
        assertThat(o.getTgUserId()).isNull();
        assertThat(java.time.Duration.between(java.time.Instant.now(), o.getPaymentDueAt()).toMinutes()).isBetween(57L, 60L);
        assertThat(letters(id, "PENDING")).isEqualTo(1);
    }

    @Test
    void oneAttemptSentManyTimesIsOneOrder() throws Exception {
        String key = key();
        String body = body("buyer@example.test", phone(), 1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Shop>> all = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            all.add(pool.submit(() -> placed(call(HttpMethod.POST, BASE, body, key))));
        }
        List<String> ids = new ArrayList<>();
        for (Future<Shop> f : all) {
            Shop s = f.get(60, TimeUnit.SECONDS);
            ids.add(s.id());
            assertThat(call(HttpMethod.GET, BASE + "/" + s.id(), null, null, s.cookie()).getStatus()).isEqualTo(200);
        }
        pool.shutdown();
        assertThat(ids).containsOnly(ids.get(0));
        assertThat(stockOf(product)).isEqualTo(49);
    }

    @Test
    void theLinkOfTheLetterNeedsTheEndOfThePhoneAndRunsOutOfAttempts() throws Exception {
        String phone = phone();
        String good = phone.substring(phone.length() - 4);
        String bad = "0000".equals(good) ? "1111" : "0000";
        String id = place(phone).id();
        String session = BASE + "/" + id + "/session";
        String token = token(id);

        assertThat(code(call(HttpMethod.POST, session, "{\"token\":\"x\",\"phoneEnd\":\"" + good + "\"}", null), json))
                .isEqualTo("403 GUEST_LINK_INVALID");
        MockHttpServletResponse in = call(HttpMethod.POST, session,
                "{\"token\":\"" + token + "\",\"phoneEnd\":\"" + good + "\"}", null);
        assertThat(in.getStatus()).isEqualTo(204);
        JsonNode contact = json.readTree(call(HttpMethod.GET, BASE + "/" + id + "/contact", null, null,
                in.getCookie("guest_order")).getContentAsString());
        assertThat(contact.get("email").asText()).doesNotContain("buyer@");
        assertThat(contact.get("canChangeEmail").asBoolean()).isFalse();

        for (int i = 0; i < 5; i++) {
            assertThat(code(call(HttpMethod.POST, session,
                    "{\"token\":\"" + token + "\",\"phoneEnd\":\"" + bad + "\"}", null), json))
                    .isEqualTo("400 GUEST_PHONE_WRONG");
        }
        assertThat(code(call(HttpMethod.POST, session,
                "{\"token\":\"" + token + "\",\"phoneEnd\":\"" + good + "\"}", null), json))
                .isEqualTo("429 GUEST_ATTEMPTS");
    }

    @Test
    void aCorrectedAddressClosesTheOldLinkAndDropsTheOldLetter() throws Exception {
        Shop a = place(phone());
        String oldToken = token(a.id());
        jdbc.update("update order_guests set link_sent_at = null where order_id = ?", UuidUtil.toBytes(a.id()));

        MockHttpServletResponse res = call(HttpMethod.PUT, BASE + "/" + a.id() + "/email",
                "{\"email\":\"right@example.test\"}", null, a.cookie());
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(res.getContentAsString()).get("email").asText()).isEqualTo("right@example.test");
        assertThat(token(a.id())).isNotEqualTo(oldToken);
        assertThat(call(HttpMethod.GET, BASE + "/" + a.id(), null, null, a.cookie()).getStatus()).isEqualTo(403);
        assertThat(call(HttpMethod.GET, BASE + "/" + a.id(), null, null, res.getCookie("guest_order")).getStatus())
                .isEqualTo(200);
        assertThat(letters(a.id(), "CANCELLED")).isEqualTo(1);
        assertThat(code(call(HttpMethod.POST, BASE + "/" + a.id() + "/letter", null, null, res.getCookie("guest_order")),
                json)).isEqualTo("429 GUEST_LETTER_WAIT");
    }

    @Test
    void switchedOffItTakesNoNewOrdersButKeepsTheOldOnesOpen() throws Exception {
        Shop a = place(phone());
        settings.update(Map.of(GuestSettings.GUEST_ENABLED, false));

        assertThat(code(call(HttpMethod.POST, BASE, body("buyer@example.test", phone(), 1), key()), json))
                .isEqualTo("409 GUEST_DISABLED");
        assertThat(call(HttpMethod.GET, BASE + "/" + a.id(), null, null, a.cookie()).getStatus()).isEqualTo(200);
        assertThat(call(HttpMethod.GET, "/api/public/guest-checkout", null, null).getContentAsString())
                .contains("\"enabled\":false");
    }

    @Test
    void theLimitsHold() throws Exception {
        assertThat(call(HttpMethod.POST, BASE, body("buyer@example.test", phone(), 3), key()).getStatus())
                .as("three of one product").isEqualTo(400);
        assertThat(code(call(HttpMethod.POST, BASE, body("not-an-address", phone(), 1), key()), json))
                .isEqualTo("400 GUEST_EMAIL_INVALID");
        String phone = phone();
        place(phone);
        place(phone);
        assertThat(code(call(HttpMethod.POST, BASE, body("buyer@example.test", phone, 1), key()), json))
                .isEqualTo("409 GUEST_PHONE_LIMIT");
        assertThat(stockOf(product)).isEqualTo(48);
    }

    @Test
    void aForeignPageCannotUseTheCookie() throws Exception {
        Shop a = place(phone());
        MockHttpServletResponse res = mvc.perform(MockMvcRequestBuilders.post(BASE + "/" + a.id() + "/cancel")
                .header("Origin", "https://evil.example").cookie(a.cookie())).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(statusOf(UuidUtil.toBytes(a.id()))).isEqualTo("NEW");
    }

    @Test
    void theGuestWritesToTheShopAndCancels() throws Exception {
        Shop a = place(phone());
        MockHttpServletResponse sent = call(HttpMethod.POST, BASE + "/" + a.id() + "/messages",
                "{\"text\":\"Можна іншого кольору?\"}", null, a.cookie());
        assertThat(sent.getStatus()).as(sent.getContentAsString()).isEqualTo(200);
        assertThat(call(HttpMethod.GET, BASE + "/" + a.id() + "/messages", null, null, a.cookie()).getContentAsString())
                .contains("іншого кольору");
        MockHttpServletResponse foreign = call(HttpMethod.POST, BASE + "/" + a.id() + "/messages",
                "{\"attachmentUrl\":\"chat/u1/x/a.png\"}", null, a.cookie());
        assertThat(foreign.getStatus()).as("somebody else's file").isEqualTo(400);

        MockHttpServletResponse cancelled = call(HttpMethod.POST, BASE + "/" + a.id() + "/cancel", null, null, a.cookie());
        assertThat(cancelled.getStatus()).as(cancelled.getContentAsString()).isEqualTo(200);
        assertThat(statusOf(UuidUtil.toBytes(a.id()))).isEqualTo("REJECTED");
        assertThat(stockOf(product)).isEqualTo(50);
    }

    @Test
    void theAdminSeesTheAddressFindsTheOrderByItAndCannotShipItUnpaid() throws Exception {
        String email = "find" + System.nanoTime() + "@example.test";
        Shop a = placed(call(HttpMethod.POST, BASE, body(email, phone(), 1), key()));
        jdbc.update("DELETE FROM admin_users WHERE telegram_user_id = ?", 9_100_000_000_113L);
        jdbc.update("INSERT INTO admin_users (telegram_user_id, name, role, active, finance, token_version) "
                + "VALUES (?, 'IT guest', 'ADMIN', 1, 0, 0)", 9_100_000_000_113L);
        String bearer = "Bearer " + jwt.issueToken(9_100_000_000_113L, Role.ADMIN, 0);
        String base = "/api/admin/orders/" + a.id();

        assertThat(admin(HttpMethod.GET, base + "/guest", null, bearer).getContentAsString()).contains(email);
        assertThat(admin(HttpMethod.GET, "/api/admin/orders?q=" + email, null, bearer).getContentAsString())
                .contains(a.id());
        String token = token(a.id());
        assertThat(admin(HttpMethod.POST, base + "/guest/letter?close=true", null, bearer).getStatus()).isEqualTo(200);
        assertThat(token(a.id())).isNotEqualTo(token);
        assertThat(code(admin(HttpMethod.PATCH, base + "/status", "{\"status\":\"APPROVED\"}", bearer), json))
                .startsWith("400");
        assertThat(statusOf(UuidUtil.toBytes(a.id()))).isEqualTo("NEW");
    }

    @Test
    void aLetterGivenUpIsShownUntilAnotherOneIsQueued() throws Exception {
        Shop a = place(phone());
        byte[] id = UuidUtil.toBytes(a.id());
        assertThat(undelivered(id)).isZero();

        jdbc.update("update mail_outbox set status = 'FAILED', last_error = '550 no such user', finished_at = now() "
                + "where ref_id = ?", id);
        assertThat(undelivered(id)).isEqualTo(1);

        jdbc.update("insert into mail_outbox (dedupe_key, kind, ref_id, recipient, subject, next_attempt_at, created_at) "
                + "values (?, 'ORDER_LINK', ?, 'b@example.test', 's', now(), now())", "it-" + a.id(), id);
        assertThat(undelivered(id)).isZero();
    }

    @Test
    void theLetterNamesTheGoodsInTheLanguageOfTheCustomer() throws Exception {
        jdbc.update("insert into content_translations (entity_type, entity_id, field, locale, text, source_hash, origin) "
                + "values ('PRODUCT', ?, 'title', 'uk', 'Килимок тестовий', sha2(?, 256), 'MANUAL')", product.getId(), product.getTitle());
        translations.invalidate();
        Shop a = place(phone());
        assertThat(jdbc.queryForObject("select body_text from mail_outbox where ref_id = ?", String.class,
                UuidUtil.toBytes(a.id()))).contains("Килимок тестовий × 1");
    }

    /** 100 ₴ of 300 online, the rest at Nova Poshta: the order ships after the prepayment and not before it. */
    @Test
    void aGuestMayPrepayAndPaysTheRestOnDelivery() throws Exception {
        product = product(30_000, 5);
        String option = prepayment();

        byte[] id = UuidUtil.toBytes(placed(call(HttpMethod.POST, BASE,
                body("buyer@example.test", phone(), 1, option), key())).id());

        Order unpaid = orders.findById(id).orElseThrow();
        assertThat(com.maxsolch.shop.order.domain.OrderMoney.amountDueMinor(unpaid)).isEqualTo(10_000);
        assertThat(com.maxsolch.shop.order.domain.OrderMoney.onlinePaymentMissing(unpaid)).isTrue();
        assertThat(jdbc.queryForObject("select body_text from mail_outbox where ref_id = ?", String.class, id))
                .containsPattern("Зараз онлайн: 100.*при отриманні на Новій пошті: 200");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> lifecycle.approve(id));

        tx.executeWithoutResult(t -> payAndApprove(id));

        Order paid = orders.findById(id).orElseThrow();
        assertThat(paid.isPaid()).isTrue();
        assertThat(com.maxsolch.shop.order.domain.OrderMoney.onlinePaymentMissing(paid)).isFalse();
        assertThat(com.maxsolch.shop.order.domain.OrderMoney.codMinor(paid)).isEqualTo(20_000);
        assertThat(admin(HttpMethod.POST, "/api/admin/orders/" + UuidUtil.toString(id) + "/guest/letter", null,
                bearer(9_100_000_000_116L, "ADMIN")).getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select body_text from mail_outbox where ref_id = ? order by id desc limit 1", String.class, id))
                .containsPattern("При отриманні на Новій пошті: 200").doesNotContain("Зараз онлайн");
        assertThat(statusOf(id)).isEqualTo("APPROVED");
    }

    /** A marked buyer who signed out is known by the phone of any earlier order, however it was typed. */
    @Test
    void theNumberOfAMarkedBuyerPaysInFull() throws Exception {
        product = product(30_000, 50);
        String option = prepayment();
        long marked = 9_100_000_000_300L + ThreadLocalRandom.current().nextInt(1_000_000);
        String phone = phone();
        String asTyped = "0" + phone.substring(4, 6) + " " + phone.substring(6, 9) + "-" + phone.substring(9, 11) + "-" + phone.substring(11);
        jdbc.update("insert into users (telegram_user_id, first_name, created_at) values (?, 'IT', now())", marked);
        byte[] old = UuidUtil.toBytes(place(phone()).id());
        jdbc.update("update orders set user_id = ?, guest_locale = null, phone = ?, status = 'REJECTED', archived_at = now() where id = ?",
                marked, asTyped, old);

        placed(call(HttpMethod.POST, BASE, body("buyer@example.test", phone, 1, option), key()));

        jdbc.update("insert into customer_flags (telegram_user_id, reason, flagged_at, flagged_by_admin_id) values (?, 'IT', now(), 1)", marked);
        try {
            MockHttpServletResponse refused = call(HttpMethod.POST, BASE, body("buyer@example.test", phone, 1, option), key());
            assertThat(code(refused, json)).isEqualTo("400 GUEST_FULL_PAYMENT_ONLY");
            assertThat(refused.getContentAsString()).contains("лише повна оплата онлайн");
            placed(call(HttpMethod.POST, BASE, body("buyer@example.test", phone, 1), key()));
            placed(call(HttpMethod.POST, BASE, body("buyer@example.test", phone(), 1, option), key()));
        } finally {
            jdbc.update("delete from customer_flags where telegram_user_id = ?", marked);
        }
    }

    private String prepayment() {
        com.maxsolch.shop.payment.domain.PaymentOption prepay = new com.maxsolch.shop.payment.domain.PaymentOption();
        prepay.setTitle("IT предоплата");
        prepay.setRequiresPrepayment(true);
        prepay.setPrepaymentMinor(10_000);
        prepay.setActive(true);
        return UuidUtil.toString(paymentOptions.save(prepay).getId());
    }

    @Test
    void aGuestCannotLeaveTheWholePaymentForDelivery() throws Exception {
        String cash = jdbc.queryForObject("select bin_to_uuid(id) from payment_options where kind = 'ON_DELIVERY' and active limit 1", String.class);
        MockHttpServletResponse res = call(HttpMethod.POST, BASE, body("buyer@example.test", phone(), 1, cash), key());
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getContentAsString()).contains("лише онлайн-оплата");
    }

    /** The server's mailbox works until one is entered; a sign-in that fails replaces nothing; the password never leaves. */
    @Test
    void onlyTheOwnerConnectsTheMailboxAndAFailedSignInChangesNothing() throws Exception {
        jdbc.update("DELETE FROM mail_account");
        String path = "/api/admin/mail";
        String body = "{\"address\":\"new@example.test\",\"password\":\"abcd efgh ijkl mnop\"}";
        String plain = bearer(9_100_000_000_114L, "ADMIN");
        String owner = bearer(9_100_000_000_115L, "SUPER_ADMIN");

        assertThat(admin(HttpMethod.PUT, path, body, plain).getStatus()).isEqualTo(403);
        // app.mail.port=1: nobody answers there
        assertThat(code(admin(HttpMethod.PUT, path, body, owner), json)).isEqualTo("409 MAIL_UNREACHABLE");
        assertThat(jdbc.queryForObject("select count(*) from mail_account", Integer.class)).isZero();
        JsonNode s = json.readTree(admin(HttpMethod.GET, path, null, plain).getContentAsString());
        assertThat(s.get("source").asText()).isEqualTo("SERVER");
        assertThat(s.get("from").asText()).isEqualTo("shop@example.test");

        jdbc.update("INSERT INTO mail_account VALUES (1, 'other@example.test', 'v1:c2VhbGVkIHdpdGggYW5vdGhlciBrZXkgb2YgYW5vdGhlciBzZXJ2ZXI=', now(), 1)");
        s = json.readTree(admin(HttpMethod.GET, path, null, owner).getContentAsString());
        assertThat(s.get("configured").asBoolean()).as("not the server's mailbox instead").isFalse();
        assertThat(s.get("broken").asBoolean()).isTrue();
        // Nothing to write with = no order that nobody could be told about, though the switch is on
        assertThat(call(HttpMethod.GET, "/api/public/guest-checkout", null, null).getContentAsString()).contains("\"enabled\":false");
        assertThat(code(call(HttpMethod.POST, BASE, body("buyer@example.test", phone(), 1), key()), json))
                .isEqualTo("409 GUEST_DISABLED");

        org.mockito.Mockito.doReturn(com.maxsolch.shop.mail.infra.SmtpClient.SignIn.OK).when(smtp).signIn(org.mockito.ArgumentMatchers.any());
        for (String address : List.of("new@example.test", "newer@example.test")) {
            MockHttpServletResponse saved = admin(HttpMethod.PUT, path, body.replace("new@example.test", address), owner);
            assertThat(saved.getContentAsString()).contains("\"from\":\"" + address + "\"", "\"source\":\"ADMIN\"").doesNotContain("abcd");
        }
        assertThat(call(HttpMethod.GET, "/api/public/guest-checkout", null, null).getContentAsString()).contains("\"enabled\":true");
        assertThat(jdbc.queryForObject("select count(*) from admin_audit_log where details like '%abcd%'", Integer.class)).isZero();
        assertThat(admin(HttpMethod.DELETE, path, null, owner).getContentAsString()).contains("SERVER");
    }

    /** The letter is written before the change is committed (they are saved or lost together), and only once. */
    @Test
    void aLetterIsWrittenInTheTransactionOfTheChange() throws Exception {
        byte[] id = UuidUtil.toBytes(place(phone()).id());
        var elsewhere = new org.springframework.transaction.support.TransactionTemplate(txManager);
        elsewhere.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        List<String> seen = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            Order told = inv.getArgument(0);
            seen.add(told.getStatus() + ", others see " + elsewhere.execute(t -> statusOf(id)));
            return null;
        }).when(customerNotifier).notifyCustomerStatus(org.mockito.ArgumentMatchers.any());

        tx.executeWithoutResult(t -> {
            payments.markPaid(id, 10_000, com.maxsolch.shop.order.domain.OrderMoneyMovement.Channel.MONO, "it", "it");
            lifecycle.approve(id);
        });

        assertThat(statusOf(id)).isEqualTo("APPROVED");
        assertThat(seen).containsExactly("APPROVED, others see NEW");
    }

    /** The real mail queue: the row goes with the change, and a letter that fails leaves the change alone. */
    @Test
    void theQueuedLetterSharesTheFateOfTheChange() throws Exception {
        byte[] id = UuidUtil.toBytes(place(phone()).id());
        org.mockito.Mockito.doAnswer(inv -> channel.send("it", "ORDER_STATUS",
                new com.maxsolch.shop.order.app.OrderCustomerChannel.To(id, null),
                l -> new com.maxsolch.shop.order.app.CustomerNote("text", List.of())))
                .when(customerNotifier).notifyCustomerStatus(org.mockito.ArgumentMatchers.any());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(t -> {
            payAndApprove(id);
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                            assertThat(statusLetters(id)).isEqualTo(1); // written already, not saved yet
                            throw new IllegalStateException("undone");
                        }
                    });
        })).hasMessage("undone");
        assertThat(statusOf(id)).isEqualTo("NEW");
        assertThat(statusLetters(id)).isZero();

        tx.executeWithoutResult(t -> payAndApprove(id));
        assertThat(statusOf(id)).isEqualTo("APPROVED");
        assertThat(statusLetters(id)).isEqualTo(1);

        byte[] other = UuidUtil.toBytes(place(phone()).id());
        org.mockito.Mockito.doThrow(new IllegalStateException("no text")).when(customerNotifier)
                .notifyCustomerStatus(org.mockito.ArgumentMatchers.any());
        tx.executeWithoutResult(t -> payAndApprove(other));
        assertThat(statusOf(other)).isEqualTo("APPROVED");
    }

    private String bearer(long tgId, String role) {
        jdbc.update("DELETE FROM admin_users WHERE telegram_user_id = ?", tgId);
        jdbc.update("INSERT INTO admin_users (telegram_user_id, name, role, active, finance, token_version) "
                + "VALUES (?, 'IT mail', ?, 1, 0, 0)", tgId, role);
        return "Bearer " + jwt.issueToken(tgId, Role.ADMIN, 0);
    }

    private void payAndApprove(byte[] id) {
        payments.markPaid(id, 10_000, com.maxsolch.shop.order.domain.OrderMoneyMovement.Channel.MONO, "it", "it");
        lifecycle.approve(id);
    }

    private int statusLetters(byte[] id) {
        return jdbc.queryForObject("select count(*) from mail_outbox where ref_id = ? and kind = 'ORDER_STATUS'",
                Integer.class, (Object) id);
    }

    private long undelivered(byte[] orderId) {
        return mailer.undelivered(100).stream().filter(u -> java.util.Arrays.equals(u.refId(), orderId)).count();
    }

    private MockHttpServletResponse admin(HttpMethod method, String path, String body, String bearer) throws Exception {
        MockHttpServletRequestBuilder rb = MockMvcRequestBuilders.request(method, path).header("Authorization", bearer);
        if (body != null) {
            rb.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MockHttpServletResponse res = mvc.perform(rb).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        return res;
    }
}
