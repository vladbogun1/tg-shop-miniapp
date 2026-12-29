package com.maxsolch.shop.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.order.app.DeliveryAddressCheck;
import com.maxsolch.shop.order.app.GuestLinks;
import com.maxsolch.shop.order.app.GuestSettings;
import com.maxsolch.shop.order.app.MessageService;
import com.maxsolch.shop.order.app.OrderLifecycle;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.app.SendMessageRequest;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentOption;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An order placed without signing in moves to an account: who may take it, and that nothing else in it changes. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"app.mail.host=127.0.0.1", "app.mail.port=1", "app.mail.tls=false",
        "app.mail.username=shop@example.test", "app.mail.password=it-only",
        "app.site.base-url=https://site.example.test"})
class GuestOrderClaimIT extends AbstractMysqlIT {

    private static final String BASE = "/api/guest/orders";
    private static final String MINE = "/api/me/guest-orders";

    @MockitoBean
    MonobankConnections banks;
    @MockitoBean
    DeliveryAddressCheck addressCheck;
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
    JwtService jwt;
    @Autowired
    OrderPayments payments;
    @Autowired
    OrderLifecycle lifecycle;
    @Autowired
    MessageService chat;
    @Autowired
    Mailer mailer;

    private final ObjectMapper json = new ObjectMapper();
    private Product product;
    private String email;
    private long me;

    record Shop(String id, Cookie cookie) {
        byte[] key() {
            return UuidUtil.toBytes(id);
        }
    }

    @BeforeEach
    void open() {
        MonobankGateway monobank = mock(MonobankGateway.class);
        when(monobank.isEnabled()).thenReturn(true);
        when(banks.serverToken()).thenReturn("token-of-the-server");
        when(banks.api(any())).thenReturn(monobank);
        when(addressCheck.check(any())).thenReturn(
                new DeliveryAddressCheck.Resolved(NpServiceType.WAREHOUSE, "Відділення 1"));
        settings.update(Map.of(GuestSettings.GUEST_ENABLED, true));
        jdbc.update("update orders set archived_at = now() where guest_locale is not null");
        product = product(30_000, 50);
        email = "claim" + System.nanoTime() + "@example.test";
        me = customer();
    }

    @AfterEach
    void close() {
        settings.update(Map.of(GuestSettings.GUEST_ENABLED, false));
    }

    // ------------------------------------------------------------------ requests

    private long customer() {
        long id = 7_200_000_000L + ThreadLocalRandom.current().nextInt(99_999_999);
        jdbc.update("insert into users (telegram_user_id, first_name, username, created_at) values (?, 'IT', 'it_buyer', now())", id);
        return id;
    }

    private MockHttpServletResponse call(HttpMethod method, String path, String body, Long user, Cookie... cookies)
            throws Exception {
        MockHttpServletRequestBuilder rb = MockMvcRequestBuilders.request(method, path)
                .header("Accept-Language", "uk").header("Origin", "https://site.example.test");
        if (path.equals(BASE)) {
            rb.header("Idempotency-Key", UUID.randomUUID().toString());
        }
        if (user != null) {
            rb.header("Authorization", "Bearer " + jwt.issueToken(user, Role.CUSTOMER));
        }
        if (cookies.length > 0) {
            rb.cookie(cookies);
        }
        if (body != null) {
            rb.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        String ip = "10." + ThreadLocalRandom.current().nextInt(250) + "." + ThreadLocalRandom.current().nextInt(250) + ".8";
        rb.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        MockHttpServletResponse res = mvc.perform(rb).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        return res;
    }

    private String said(MockHttpServletResponse res) throws Exception {
        String body = res.getContentAsString();
        return res.getStatus() + (body.isEmpty() ? "" : " " + json.readTree(body).path("code").asText());
    }

    /** With a prepayment of 100 ₴ out of 300 ₴. */
    private Shop place() throws Exception {
        PaymentOption prepay = new PaymentOption();
        prepay.setTitle("IT предоплата");
        prepay.setRequiresPrepayment(true);
        prepay.setPrepaymentMinor(10_000);
        prepay.setActive(true);
        String phone = "+38067" + (1_000_000 + ThreadLocalRandom.current().nextInt(8_999_999));
        MockHttpServletResponse res = call(HttpMethod.POST, BASE, """
                {"email":"%s","locale":"uk","order":{"items":[{"productId":"%s","quantity":1}],
                "customerName":"Мама Гостя","recipientLastName":"Гість","recipientFirstName":"Мама","phone":"%s",
                "deliveryMethod":"NOVA_POSHTA","npCityRef":"8d5a980d-391c-11dd-90d9-001a92567626","npCityName":"Київ",
                "npWarehouseRef":"1ec09d88-e1c2-11e3-8c4a-0050568002cf","npWarehouseName":"Відділення 1",
                "npServiceType":"WAREHOUSE","paymentOptionId":"%s"}}""".formatted(email, id(product), phone,
                UuidUtil.toString(paymentOptions.save(prepay).getId())), null);
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(200);
        return new Shop(json.readTree(res.getContentAsString()).get("orderId").asText(), res.getCookie("guest_order"));
    }

    private Shop placePaid() throws Exception {
        Shop s = place();
        tx.executeWithoutResult(t -> payments.markPaid(s.key(), 10_000, OrderMoneyMovement.Channel.MONO, "it", "it"));
        return s;
    }

    private MockHttpServletResponse ask(long user, String address) throws Exception {
        return call(HttpMethod.POST, MINE + "/code", "{\"email\":\"" + address + "\"}", user);
    }

    private int codeLetters(String address) {
        return jdbc.queryForObject("select count(*) from mail_outbox where recipient = ? and kind = 'CLAIM_CODE'",
                Integer.class, address);
    }

    private String codeFrom(String address) {
        String text = jdbc.queryForObject("select body_text from mail_outbox where recipient = ? and kind = 'CLAIM_CODE' "
                + "order by id desc limit 1", String.class, address);
        Matcher m = Pattern.compile("\\b(\\d{6})\\b").matcher(text);
        assertThat(m.find()).as(text).isTrue();
        return m.group(1);
    }

    private MockHttpServletResponse type(long user, String code) throws Exception {
        return call(HttpMethod.POST, MINE + "/open", "{\"code\":\"" + code + "\"}", user);
    }

    private MockHttpServletResponse add(long user, String... ids) throws Exception {
        return call(HttpMethod.POST, MINE + "/add", "{\"orderIds\":" + json.writeValueAsString(ids) + "}", user);
    }

    private MockHttpServletResponse claim(Shop s, Long user, Cookie cookie) throws Exception {
        return call(HttpMethod.POST, BASE + "/" + s.id() + "/claim", null, user, cookie);
    }

    private Order load(Shop s) {
        return orders.findById(s.key()).orElseThrow();
    }

    private Cookie fromLetter(Shop s) {
        OrderGuest guest = guests.findById(s.key()).orElseThrow();
        return new Cookie("guest_order", links.session(guest, false));
    }

    // ------------------------------------------------------------------ by the code

    @Test
    void theCodeFromTheMailboxShowsItsOrdersAndAddsTheChosenOnes() throws Exception {
        Shop paid = placePaid();
        Shop unpaid = place();

        assertThat(ask(me, " " + email.toUpperCase() + " ").getStatus()).isEqualTo(204);
        String subject = jdbc.queryForObject("select subject from mail_outbox where recipient = ? and kind = 'CLAIM_CODE'",
                String.class, email);
        assertThat(subject).as("the subject goes to the journal").doesNotContain(codeFrom(email));
        assertThat(said(add(me, paid.id()))).as("not confirmed yet").isEqualTo("403 GUEST_CODE_REQUIRED");

        JsonNode list = json.readTree(type(me, codeFrom(email)).getContentAsString());
        assertThat(list).hasSize(2);
        for (JsonNode one : list) {
            assertThat(one.get("canAdd").asBoolean()).isEqualTo(one.at("/order/id").asText().equals(paid.id()));
        }

        JsonNode done = json.readTree(add(me, paid.id(), unpaid.id()).getContentAsString());
        assertThat(done.get(0).get("problem").isNull()).isTrue();
        assertThat(done.get(1).get("problem").asText()).contains("спершу оплатіть");
        assertThat(load(paid).getUserId()).isEqualTo(me);
        assertThat(load(paid).getTgUserId()).isEqualTo(me);
        assertThat(load(paid).getTgUsername()).isEqualTo("it_buyer");
        assertThat(load(unpaid).isGuest()).isTrue();
        assertThat(call(HttpMethod.GET, "/api/me/orders", null, me).getContentAsString()).contains(paid.id()).doesNotContain(unpaid.id());
        assertThat(call(HttpMethod.GET, "/api/me/orders/" + paid.id(), null, me).getStatus()).isEqualTo(200);
        assertThat(json.readTree(add(me, paid.id()).getContentAsString()).get(0).get("problem").isNull())
                .as("the second tap").isTrue();
    }

    @Test
    void anAddressWithoutOrdersGetsTheSameAnswerAndNoLetter() throws Exception {
        String nobody = "nobody" + System.nanoTime() + "@example.test";
        assertThat(ask(me, nobody).getStatus()).isEqualTo(204);
        assertThat(codeLetters(nobody)).isZero();
        assertThat(said(type(me, "123456"))).isEqualTo("400 GUEST_CODE_WRONG");
        assertThat(said(ask(me, nobody))).as("the pause is the same too").isEqualTo("429 GUEST_LETTER_WAIT");
        assertThat(said(ask(customer(), "not-an-address"))).isEqualTo("400 GUEST_EMAIL_INVALID");
    }

    @Test
    void fiveWrongCodesCloseEvenTheRightOne() throws Exception {
        placePaid();
        ask(me, email);
        String good = codeFrom(email);
        String bad = "000000".equals(good) ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThat(said(type(me, bad))).isEqualTo("400 GUEST_CODE_WRONG");
        }
        assertThat(said(type(me, good))).isEqualTo("429 GUEST_CODE_ATTEMPTS");
    }

    @Test
    void theCodeIsOnlyForWhoAskedAndOnlyForAWhile() throws Exception {
        Shop s = placePaid();
        ask(me, email);
        String code = codeFrom(email);
        long other = customer();
        assertThat(said(type(other, code))).isEqualTo("400 GUEST_CODE_EXPIRED");
        ask(other, "other" + System.nanoTime() + "@example.test");
        assertThat(said(type(other, code))).isEqualTo("400 GUEST_CODE_WRONG");

        jdbc.update("update guest_claim_codes set expires_at = now() - interval 1 day where user_id = ?", me);
        assertThat(said(type(me, code))).isEqualTo("400 GUEST_CODE_EXPIRED");
        assertThat(said(add(me, s.id()))).isEqualTo("400 GUEST_CODE_EXPIRED");
    }

    @Test
    void codesRunOutPerCustomerAndPerMailbox() throws Exception {
        placePaid();
        for (int i = 0; i < 5; i++) {
            assertThat(ask(me, email).getStatus()).isEqualTo(204);
            jdbc.update("update guest_claim_codes set created_at = created_at - interval 2 minute where user_id = ?", me);
        }
        assertThat(said(ask(me, "any@example.test"))).isEqualTo("429 GUEST_CODE_LIMIT");
        assertThat(said(ask(customer(), email))).as("somebody else asks the same mailbox").isEqualTo("429 GUEST_CODE_LIMIT");
    }

    @Test
    void anOrderOfAnotherMailboxCannotBeSlippedIn() throws Exception {
        Shop foreign = placePaid();
        email = "mine" + System.nanoTime() + "@example.test";
        placePaid();
        ask(me, email);
        type(me, codeFrom(email));
        JsonNode done = json.readTree(add(me, foreign.id()).getContentAsString());
        assertThat(done.get(0).get("problem").isNull()).isFalse();
        assertThat(load(foreign).isGuest()).isTrue();
    }

    // ------------------------------------------------------------------ from the order's page

    @Test
    void theBrowserOfTheCheckoutNeedsNoCodeAndTheLinkOfALetterDoes() throws Exception {
        Shop s = placePaid();
        assertThat(claim(s, null, s.cookie()).getStatus()).as("the site renews the sign-in on 401").isEqualTo(401);
        assertThat(said(claim(s, me, fromLetter(s)))).isEqualTo("403 GUEST_CODE_REQUIRED");
        assertThat(contact(s, s.cookie())).isEqualTo("HERE");
        assertThat(contact(s, fromLetter(s))).isEqualTo("CODE");
        assertThat(load(s).isGuest()).isTrue();

        assertThat(claim(s, me, s.cookie()).getStatus()).isEqualTo(204);
        assertThat(load(s).getUserId()).isEqualTo(me);
        assertThat(said(call(HttpMethod.GET, BASE + "/" + s.id(), null, null, s.cookie())))
                .as("the old page leads to the account").isEqualTo("409 GUEST_ORDER_LINKED");
        assertThat(said(call(HttpMethod.GET, BASE + "/" + s.id(), null, null)))
                .as("a stranger learns nothing").isEqualTo("403 GUEST_SESSION_REQUIRED");
        String token = links.url(load(s), guests.findById(s.key()).orElseThrow()).split("#")[1];
        assertThat(said(call(HttpMethod.POST, BASE + "/" + s.id() + "/session",
                "{\"token\":\"" + token + "\",\"phoneEnd\":\"0000\"}", null))).isEqualTo("409 GUEST_ORDER_LINKED");
    }

    private String contact(Shop s, Cookie cookie) throws Exception {
        return json.readTree(call(HttpMethod.GET, BASE + "/" + s.id() + "/contact", null, null, cookie).getContentAsString())
                .get("addToAccount").asText();
    }

    @Test
    void anUnpaidOrderStaysWithTheGuest() throws Exception {
        Shop s = place();
        assertThat(contact(s, s.cookie())).isEqualTo("null");
        assertThat(said(claim(s, me, s.cookie()))).isEqualTo("409 GUEST_ORDER_UNPAID");
        assertThat(load(s).isGuest()).isTrue();
    }

    @Test
    void twoAtOnceAndOnlyOneGetsIt() throws Exception {
        Shop s = placePaid();
        long rival = customer();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<Integer>> both = new ArrayList<>();
        for (long who : List.of(me, rival)) {
            both.add(pool.submit(() -> claim(s, who, s.cookie()).getStatus()));
        }
        List<Integer> answers = List.of(both.get(0).get(60, TimeUnit.SECONDS), both.get(1).get(60, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(answers).containsExactlyInAnyOrder(204, 409);
        assertThat(load(s).getUserId()).isEqualTo(answers.get(0) == 204 ? me : rival);
    }

    // ------------------------------------------------------------------ what changes and what must not

    /** The prepaid order must be shipped after the move exactly as before it, with the same cash on delivery. */
    @Test
    void moneyStatusAndRecipientStayAndTheParcelStillGoes() throws Exception {
        Shop s = placePaid();
        Order before = load(s);
        assertThat(claim(s, me, s.cookie()).getStatus()).isEqualTo(204);
        Order after = load(s);

        assertThat(after.isGuest()).isFalse();
        assertThat(OrderMoney.amountDueMinor(after)).isEqualTo(OrderMoney.amountDueMinor(before)).isZero();
        assertThat(OrderMoney.codMinor(after)).isEqualTo(OrderMoney.codMinor(before)).isEqualTo(20_000);
        assertThat(OrderMoney.onlinePaymentMissing(after)).isEqualTo(OrderMoney.onlinePaymentMissing(before)).isFalse();
        assertThat(OrderMoney.topUpNotice(after)).as("no «top up» message").isNull();
        assertThat(after.getTotalMinor()).isEqualTo(before.getTotalMinor());
        assertThat(after.getReceivedMinor()).isEqualTo(before.getReceivedMinor());
        assertThat(after.getPhone()).isEqualTo(before.getPhone());
        assertThat(after.getCustomerName()).isEqualTo(before.getCustomerName());
        assertThat(after.deliveryTarget()).isEqualTo(before.deliveryTarget());
        assertThat(after.getStatus()).isEqualTo(before.getStatus());

        lifecycle.approve(s.key());
        assertThat(statusOf(s.key())).isEqualTo("APPROVED");
    }

    @Test
    void fromThenOnTheBotWritesAndTheMailIsSilent() throws Exception {
        Shop s = placePaid();
        chat.postAdminMessage(s.key(), 1L, "Shop", new SendMessageRequest("Ще не надіслане", "TEXT", null, null, null, null));
        verify(customerNotifier, never()).onAdminChatMessage(any(), any());
        assertThat(claim(s, me, s.cookie()).getStatus()).isEqualTo(204);
        verify(customerNotifier, times(1)).notifyCustomerClaimed(any());
        verify(customerNotifier, times(1)).onAdminChatMessage(any(), eq("Ще не надіслане"));
        verify(sellerNotifier, times(1)).onStatusChanged(any());
        assertThat(jdbc.queryForObject("select count(*) from mail_outbox where ref_id = ? and status = 'PENDING'",
                Integer.class, (Object) s.key())).as("the letters still waiting are dropped").isZero();
        int letters = letters(s);
        clearInvocations(customerNotifier);

        lifecycle.approve(s.key());

        verify(customerNotifier, times(1)).notifyCustomerStatus(any());
        verify(customerNotifier, never()).notifyCustomerClaimed(any());
        assertThat(letters(s)).isEqualTo(letters);
        assertThat(jdbc.queryForObject("select count(*) from activity_log where order_id = ? and type = 'GUEST_ORDER_ADDED'",
                Integer.class, (Object) s.key())).isEqualTo(1);
    }

    private int letters(Shop s) {
        return jdbc.queryForObject("select count(*) from mail_outbox where ref_id = ?", Integer.class, (Object) s.key());
    }
}
