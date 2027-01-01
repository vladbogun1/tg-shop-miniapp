package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.journal.app.ActivityLog;
import java.time.Clock;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.payment.infra.PaymentProperties;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.jobs.InMemoryLockProvider;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.OrderShipmentView;
import com.maxsolch.shop.order.app.ParcelGuard;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OnlinePaymentServiceTest {

    @Mock
    MonobankGateway mono;
    @Mock
    PaymentInvoiceRepository invoices;
    @Mock
    OrderLookup orders;
    @Mock
    TransactionTemplate tx;
    @Mock
    PaymentStatusApplier applier;

    /** The waybill of the order, when it has one. */
    private final Map<String, OrderShipmentView.ShipmentBrief> parcel = new HashMap<>();
    PaymentProperties props;
    OnlinePaymentService service;
    OnlineRefunds refunds;

    @BeforeEach
    void setUp() {
        props = new PaymentProperties();
        props.getSite().setBaseUrl("https://chisetup.com.ua");
        props.setWebappBaseUrl("https://app.chisetup.com.ua");
        DbLocks locks = new DbLocks(new InMemoryLockProvider(), Clock.systemUTC());
        service = new OnlinePaymentService(OneCashier.of(mono), invoices, orders, props, applier,
                mock(ActivityLog.class), Clock.systemUTC(), locks, OneCashier.saving(invoices),
                new ParcelGuard(ids -> parcel));
        refunds = new OnlineRefunds(OneCashier.of(mono), invoices, service, tx, locks, Clock.systemUTC());
        lenient().when(mono.isEnabled()).thenReturn(true);
    }

    // ------------------------------------------------------------------ fixtures

    private static OrderItem line(String title, String variant, long price, int qty) {
        OrderItem it = new OrderItem();
        OrderFixtures.set(it, "productId", UuidUtil.randomBytes());
        OrderFixtures.set(it, "titleSnapshot", title);
        OrderFixtures.set(it, "variantNameSnapshot", variant);
        OrderFixtures.set(it, "priceMinorSnapshot", price);
        OrderFixtures.set(it, "quantity", qty);
        return it;
    }

    /** NEW order, 2 × 300 + 1 × 400 = 1000 UAH, due in 20 hours. */
    private static Order order() {
        Order o = new Order();
        OrderFixtures.set(o, "id", UuidUtil.randomBytes());
        OrderStates.withStatus(o, OrderStatus.NEW);
        OrderFixtures.set(o, "items", new ArrayList<>(List.of(line("Свеча", "Лаванда", 300_00, 2), line("Плед", null, 400_00, 1))));
        OrderFixtures.set(o, "subtotalMinor", 1000_00);
        OrderFixtures.set(o, "totalMinor", 1000_00);
        OrderFixtures.set(o, "paymentDueAt", Instant.now().plus(Duration.ofHours(20)));
        return o;
    }

    private PaymentInvoice invoice(Order o, String status, long amount, Instant expiresAt) {
        PaymentInvoice inv = new PaymentInvoice();
        OrderFixtures.set(inv, "orderId", o.getId());
        OrderFixtures.set(inv, "externalId", "inv-" + status);
        OrderFixtures.set(inv, "amountMinor", amount);
        OrderFixtures.set(inv, "status", status);
        OrderFixtures.set(inv, "pageUrl", "https://pay.mbnk.biz/inv-" + status);
        OrderFixtures.set(inv, "expiresAt", expiresAt);
        return inv;
    }

    private void given(Order o, PaymentInvoice... existing) {
        when(orders.findWithItems(o.getId())).thenReturn(Optional.of(o));
        lenient().when(invoices.findByOrderIdOrderByCreatedAtDesc(o.getId())).thenReturn(List.of(existing));
    }

    private static String code(Throwable t) {
        return ((DomainException) t).getCode();
    }

    // ------------------------------------------------------------------ basket

    @Test
    void basket_isItemisedWhenTheLinesAddUpToTheAmount() {
        Order o = order();
        o.addLine(line("Подарок", null, 0, 1)); // gifts are not on the receipt

        List<MonobankGateway.BasketItem> basket = PaymentBasket.of(o, 1000_00, "abcd1234");

        assertThat(basket).extracting(MonobankGateway.BasketItem::name).containsExactly("Свеча (Лаванда)", "Плед");
        assertThat(basket).extracting(MonobankGateway.BasketItem::qty).containsExactly(2L, 1L);
        assertThat(basket.stream().mapToLong(b -> b.sum() * b.qty()).sum()).isEqualTo(1000_00);
    }

    @Test
    void basket_prepaymentIsOneLine() {
        Order o = order();
        OrderFixtures.set(o, "prepaymentMinor", 100_00);

        List<MonobankGateway.BasketItem> basket = PaymentBasket.of(o, 100_00, "abcd1234");

        assertThat(basket).singleElement().satisfies(b -> {
            assertThat(b.name()).isEqualTo("Передоплата за замовлення #abcd1234");
            assertThat(b.qty()).isEqualTo(1);
            assertThat(b.sum()).isEqualTo(100_00);
        });
    }

    @Test
    void basket_discountedOrderIsOneLine() {
        Order o = order();
        OrderFixtures.set(o, "discountMinor", 50_00);
        OrderFixtures.set(o, "totalMinor", 950_00);

        List<MonobankGateway.BasketItem> basket = PaymentBasket.of(o, 950_00, "abcd1234");

        assertThat(basket).singleElement().satisfies(b -> {
            assertThat(b.name()).isEqualTo("Оплата замовлення #abcd1234");
            assertThat(b.sum()).isEqualTo(950_00);
        });
    }

    // ------------------------------------------------------------------ start

    @Test
    void start_createsAnInvoiceForWhatIsDue() {
        Order o = order();
        given(o);
        when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-new", "https://pay/inv-new"));

        OnlinePaymentService.StartedPayment started = service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "en");

        assertThat(started.invoiceId()).isEqualTo("inv-new");
        assertThat(started.pageUrl()).isEqualTo("https://pay/inv-new");
        assertThat(started.amountMinor()).isEqualTo(1000_00);
        ArgumentCaptor<MonobankGateway.CreateInvoice> req = ArgumentCaptor.forClass(MonobankGateway.CreateInvoice.class);
        verify(mono).createInvoice(req.capture());
        assertThat(req.getValue().amount()).isEqualTo(1000_00);
        assertThat(req.getValue().reference()).isEqualTo(UuidUtil.toString(o.getId()));
        assertThat(req.getValue().webHookUrl()).isEqualTo("https://chisetup.com.ua/api/payments/mono/webhook");
        assertThat(req.getValue().redirectUrl())
                .isEqualTo("https://chisetup.com.ua/en/account/orders/" + UuidUtil.toString(o.getId()) + "?payment=return");
        ArgumentCaptor<PaymentInvoice> saved = ArgumentCaptor.forClass(PaymentInvoice.class);
        verify(invoices).save(saved.capture());
        assertThat(saved.getValue().getAmountMinor()).isEqualTo(1000_00);
        assertThat(saved.getValue().getStatus()).isEqualTo(PaymentInvoice.CREATED);
    }

    @Test
    void start_prepaymentAsksOnlyForThePrepayment() {
        Order o = order();
        OrderFixtures.set(o, "prepaymentMinor", 100_00);
        given(o);
        when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-new", "https://pay/inv-new"));

        assertThat(service.start(o.getId(), OnlinePaymentService.ReturnTo.MINIAPP, "uk").amountMinor()).isEqualTo(100_00);
    }

    @Test
    void start_reusesALiveInvoiceForTheSameAmount() {
        Order o = order();
        PaymentInvoice live = invoice(o, PaymentInvoice.CREATED, 1000_00, Instant.now().plus(Duration.ofMinutes(30)));
        given(o, live);

        OnlinePaymentService.StartedPayment started = service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk");

        assertThat(started.invoiceId()).isEqualTo(live.getExternalId());
        assertThat(started.pageUrl()).isEqualTo(live.getPageUrl());
        verify(mono, never()).createInvoice(any());
        verify(invoices, never()).save(any());
    }

    @Test
    void start_refusesWhileTheBankIsProcessingAPayment() {
        Order o = order();
        given(o, invoice(o, PaymentInvoice.PROCESSING, 1000_00, Instant.now().plus(Duration.ofMinutes(30))));

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_IN_PROGRESS"));
        verify(mono, never()).createInvoice(any());
    }

    @Test
    void start_refusesWhenNothingIsDue() {
        Order o = order();
        OrderFixtures.set(o, "receivedMinor", 1000_00);
        OrderFixtures.set(o, "paid", true);
        given(o);

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("NOT_PAYABLE"));
        verify(mono, never()).createInvoice(any());
    }

    /** «По желанию»: until the parcel leaves the rest may be paid online; then Nova Poshta collects it. */
    @Test
    void start_refusesAParcelSentWithTheRestOnDelivery() {
        Order o = order();
        OrderStates.withStatus(o, OrderStatus.SHIPPED);
        OrderFixtures.set(o, "receivedMinor", 100_00);
        OrderFixtures.set(o, "paid", true);
        OrderFixtures.set(o, "balanceOnDelivery", true);
        given(o);

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("NOT_PAYABLE"));
        verify(mono, never()).createInvoice(any());
    }

    /** NP took the parcel, its poll has not moved the order to SHIPPED yet; a mandatory top-up «sent anyway» too. */
    @ParameterizedTest
    @CsvSource({"true,90000,false", "true,0,true", "false,90000,true"})
    void start_looksAtTheMoneyOnTheWaybillNpHas(boolean handedOver, long codMinor, boolean payable) {
        Order o = order();
        OrderStates.withStatus(o, OrderStatus.APPROVED);
        OrderFixtures.set(o, "receivedMinor", 100_00);
        OrderFixtures.set(o, "paid", true);
        given(o);
        parcel.put("x", new OrderShipmentView.ShipmentBrief("204500", "API", null, handedOver ? "IN_TRANSIT" : "CREATED",
                null, null, null, null, null, null, null, codMinor, null, null, null, null, null, null, null, null,
                null, null, null, null, handedOver));
        if (payable) {
            when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-x", "https://pay/inv-x"));
            assertThat(service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk").amountMinor()).isEqualTo(900_00);
        } else {
            assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                    .satisfies(t -> assertThat(code(t)).isEqualTo("NOT_PAYABLE"));
        }
    }

    @Test
    void start_refusesARejectedOrder() {
        Order o = order();
        OrderStates.withStatus(o, OrderStatus.REJECTED);
        given(o);

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("NOT_PAYABLE"));
        verify(mono, never()).createInvoice(any());
    }

    @Test
    void start_refusesAnOrderCancelledForNonPayment() {
        Order o = order();
        OrderStates.withStatus(o, OrderStatus.REJECTED);
        OrderFixtures.set(o, "rejectReasonCode", "PAYMENT_TIMEOUT");
        given(o);

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_EXPIRED"));
    }

    @Test
    void start_refusesAfterTheDeadline() {
        Order o = order();
        OrderFixtures.set(o, "paymentDueAt", Instant.now().minusSeconds(1));
        given(o);

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_EXPIRED"));
        verify(mono, never()).createInvoice(any());
    }

    @Test
    void start_approvedOrderIsPayablePastTheDeadline() {
        // The shop approved it (maybe agreed in the chat): the customer may pay late until it is rejected.
        Order o = order();
        OrderStates.withStatus(o, OrderStatus.APPROVED);
        OrderFixtures.set(o, "prepaymentMinor", 100_00);
        OrderFixtures.set(o, "paymentDueAt", Instant.now().minus(Duration.ofHours(5)));
        given(o);
        when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-late", "https://pay/inv-late"));

        OnlinePaymentService.StartedPayment started = service.start(o.getId(), OnlinePaymentService.ReturnTo.MINIAPP, "uk");

        assertThat(started.amountMinor()).isEqualTo(100_00);
        ArgumentCaptor<MonobankGateway.CreateInvoice> req = ArgumentCaptor.forClass(MonobankGateway.CreateInvoice.class);
        verify(mono).createInvoice(req.capture());
        // The page lives its normal TTL, not cut to the past deadline.
        assertThat(req.getValue().validitySeconds()).isGreaterThan(60);
    }

    @Test
    void start_topUpOfAPaidOrderAfterAnItemWasAdded() {
        // Paid 1000 in full, then the shop added a 250 item: only the difference is invoiced,
        // and the long-gone checkout deadline does not apply to a paid order.
        Order o = order();
        OrderFixtures.set(o, "paid", true);
        OrderFixtures.set(o, "receivedMinor", 1000_00);
        OrderFixtures.set(o, "totalMinor", 1250_00);
        OrderFixtures.set(o, "paymentDueAt", Instant.now().minus(Duration.ofDays(2)));
        given(o);
        when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-top", "https://pay/inv-top"));

        OnlinePaymentService.StartedPayment started = service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk");

        assertThat(started.amountMinor()).isEqualTo(250_00);
        ArgumentCaptor<MonobankGateway.CreateInvoice> req = ArgumentCaptor.forClass(MonobankGateway.CreateInvoice.class);
        verify(mono).createInvoice(req.capture());
        assertThat(req.getValue().amount()).isEqualTo(250_00);
        assertThat(req.getValue().validitySeconds()).isGreaterThan(60);
    }

    @Test
    void start_refusesWhenOnlinePaymentIsOff() {
        when(mono.isEnabled()).thenReturn(false);

        assertThatThrownBy(() -> service.start(UuidUtil.randomBytes(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .isInstanceOf(DomainException.Conflict.class)
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_UNAVAILABLE"));
        verify(orders, never()).findWithItems(any());
    }

    // ------------------------------------------------------------------ refund

    private PaymentInvoice paidInvoice(Order o, long amount, long refunded) {
        PaymentInvoice inv = invoice(o, "success", amount, Instant.now().plus(Duration.ofDays(1)));
        OrderFixtures.set(inv, "appliedAt", Instant.now().minus(Duration.ofHours(1)));
        OrderFixtures.set(inv, "refundedMinor", refunded);
        when(invoices.findByProviderAndExternalId(PaymentInvoice.PROVIDER_MONOBANK, inv.getExternalId()))
                .thenReturn(Optional.of(inv));
        return inv;
    }

    @Test
    void refund_secondRequestWhileTheFirstIsAtTheBankIsRefusedAndTheBankIsAskedOnce() throws Exception {
        Order o = order();
        PaymentInvoice inv = paidInvoice(o, 1000_00, 0);
        java.util.concurrent.CountDownLatch atBank = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        when(mono.cancel(anyString(), anyString(), any(), any())).thenAnswer(a -> {
            atBank.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return "ok";
        });
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var first = pool.submit(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L));
            assertThat(atBank.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L))
                    .isInstanceOf(DomainException.BadRequest.class)
                    .satisfies(e -> assertThat(((DomainException) e).errorCode().name()).isEqualTo("REFUND_IN_PROGRESS"));

            release.countDown();
            first.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        verify(mono, org.mockito.Mockito.times(1)).cancel(anyString(), anyString(), any(), any());
    }

    @Test
    void refund_releasesTheLockSoTheNextRequestIsNotRefusedForGood() {
        Order o = order();
        PaymentInvoice inv = paidInvoice(o, 1000_00, 0);
        when(mono.cancel(anyString(), anyString(), any(), any())).thenThrow(new MonobankGateway.MonobankException(400, "no", "no"));

        assertThatThrownBy(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L))
                .satisfies(e -> assertThat(((DomainException) e).errorCode().name()).isEqualTo("MONO_REFUND_REJECTED"));
        assertThatThrownBy(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L))
                .satisfies(e -> assertThat(((DomainException) e).errorCode().name()).isEqualTo("MONO_REFUND_REJECTED"));
    }

    @Test
    void refund_sameRefundGetsTheSameRequestNumberAtTheBank() {
        Order o = order();
        PaymentInvoice inv = paidInvoice(o, 1000_00, 0);

        refunds.refund(o.getId(), inv.getExternalId(), 100_00L);
        refunds.refund(o.getId(), inv.getExternalId(), 100_00L);
        refunds.refund(o.getId(), inv.getExternalId(), 150_00L);

        ArgumentCaptor<String> ref = ArgumentCaptor.forClass(String.class);
        verify(mono, org.mockito.Mockito.times(3)).cancel(anyString(), ref.capture(), any(), any());
        assertThat(ref.getAllValues().get(0)).isEqualTo(ref.getAllValues().get(1));
        assertThat(ref.getAllValues().get(2)).isNotEqualTo(ref.getAllValues().get(0));
    }

    @Test
    void refund_isRefusedWhileThePreviousOneWaitsForTheBank() {
        Order o = order();
        PaymentInvoice inv = paidInvoice(o, 1000_00, 0);
        inv.awaitRefundUntil(Instant.now().plus(Duration.ofHours(1)));

        assertThatThrownBy(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L))
                .satisfies(e -> assertThat(((DomainException) e).errorCode().name()).isEqualTo("MONO_REFUND_PENDING"));
        verify(mono, never()).cancel(anyString(), anyString(), any(), any());
    }

    @Test
    void refund_amountAboveTheRemainderIsRefused() {
        Order o = order();
        PaymentInvoice inv = paidInvoice(o, 1000_00, 950_00);

        assertThatThrownBy(() -> refunds.refund(o.getId(), inv.getExternalId(), 100_00L))
                .satisfies(e -> assertThat(((DomainException) e).errorCode().name()).isEqualTo("REFUND_AMOUNT_OUT_OF_RANGE"));
        verify(mono, never()).cancel(anyString(), anyString(), any(), any());
    }

    // ------------------------------------------------------------------ an order placed without signing in

    @Test
    void guest_noNewPageWhenThereIsNoTimeLeftToPay() {
        Order o = order();
        o.placeAsGuest("uk");
        o.payBefore(Instant.now().plus(Duration.ofMinutes(2)));
        given(o);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("PAYMENT_EXPIRED"));
        org.mockito.Mockito.verify(mono, org.mockito.Mockito.never()).createInvoice(any());
    }

    @Test
    void guest_noSecondPageUntilTheBankClosedTheFirst() {
        Order o = order();
        o.placeAsGuest("uk");
        PaymentInvoice old = invoice(o, PaymentInvoice.CREATED, 900_00, Instant.now().plus(Duration.ofMinutes(30)));
        OrderFixtures.set(old, "id", UuidUtil.randomBytes());
        given(o, old);
        when(invoices.findById(old.getId())).thenReturn(Optional.of(old));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("PAYMENT_IN_PROGRESS"));
        org.mockito.Mockito.verify(mono, org.mockito.Mockito.never()).createInvoice(any());
    }

    @Test
    void guest_theBankSendsBackToThePageOfTheLetter() {
        Order o = order();
        o.placeAsGuest("ru");
        assertThat(new PaymentReturnUrls(props).redirectUrl(o, OnlinePaymentService.ReturnTo.SITE, "ru", false))
                .isEqualTo("https://chisetup.com.ua/ru/o/" + UuidUtil.toString(o.getId()) + "?payment=return");
        assertThat(new PaymentReturnUrls(props).redirectUrl(o, OnlinePaymentService.ReturnTo.SITE, "ru", true))
                .isEqualTo("https://chisetup.com.ua/ru/pay-return?order=" + UuidUtil.toString(o.getId()) + "&embedded=1&guest=1");
    }

    // ------------------------------------------------------------------ a guest's declined card

    private PaymentInvoice declined(Order o) {
        PaymentInvoice inv = invoice(o, PaymentInvoice.FAILURE, 1000_00, Instant.now().plus(Duration.ofMinutes(20)));
        given(o, inv);
        return inv;
    }

    @Test
    void start_aGuestsDeclinedPageIsClosedBeforeAnotherOneOpens() {
        Order o = order();
        o.placeAsGuest("uk");
        PaymentInvoice old = declined(o);
        when(invoices.findById(any())).thenReturn(Optional.of(old));
        when(mono.createInvoice(any())).thenReturn(new MonobankGateway.CreatedInvoice("inv-new", "https://pay/inv-new"));

        assertThat(service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk").invoiceId()).isEqualTo("inv-new");

        verify(mono).remove(old.getExternalId());
    }

    /** Not closed for certain = it may still take money: the customer goes on with it, there is never a second one. */
    @Test
    void start_aGuestsDeclinedPageTheBankDidNotCloseIsUsedAgain() {
        Order o = order();
        o.placeAsGuest("uk");
        PaymentInvoice old = declined(o);
        when(invoices.findById(any())).thenReturn(Optional.of(old));
        org.mockito.Mockito.doThrow(new MonobankGateway.MonobankException(0, null, "timeout"))
                .when(mono).remove(old.getExternalId());

        assertThat(service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk").invoiceId())
                .isEqualTo(old.getExternalId());

        OrderFixtures.set(old, "amountMinor", 500_00); // the sum changed meanwhile: nothing safe to offer
        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_IN_PROGRESS"));
        verify(mono, never()).createInvoice(any());
    }

    @Test
    void start_aGuestsDeclinedPagePaidMeanwhileOpensNoOther() {
        Order o = order();
        o.placeAsGuest("uk");
        declined(o);
        when(invoices.findById(any())).thenReturn(Optional.of(
                invoice(o, PaymentInvoice.SUCCESS, 1000_00, Instant.now().plus(Duration.ofMinutes(20)))));

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_IN_PROGRESS"));
        verify(mono, never()).createInvoice(any());
    }

    /** A page of another seller's cashier is never offered to a guest, even when the bank would not close it. */
    @Test
    void start_aGuestsDeclinedPageOfAnotherCashierIsNotGoneOnWith() {
        Order o = order();
        o.placeAsGuest("uk");
        PaymentInvoice old = declined(o);
        OrderFixtures.set(old, "sellerId", UuidUtil.randomBytes());
        when(invoices.findById(any())).thenReturn(Optional.of(old));
        org.mockito.Mockito.doThrow(new MonobankGateway.MonobankException(0, null, "timeout"))
                .when(mono).remove(old.getExternalId());

        assertThatThrownBy(() -> service.start(o.getId(), OnlinePaymentService.ReturnTo.SITE, "uk"))
                .satisfies(t -> assertThat(code(t)).isEqualTo("PAYMENT_IN_PROGRESS"));
        verify(mono, never()).createInvoice(any());
    }
}
