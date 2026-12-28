package com.maxsolch.shop.payment.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.Contact;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderConfig;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderWarehouse;
import com.maxsolch.shop.delivery.app.NpAccountAdmin;
import com.maxsolch.shop.delivery.app.NpStub;
import com.maxsolch.shop.delivery.infra.DeliveryProperties;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderMerge;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.app.OrderSellers;
import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.MonobankInvoiceStatus;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.SellerAdmin;
import com.maxsolch.shop.seller.app.SellerAdmin.PlanRequest;
import com.maxsolch.shop.seller.app.SellerAdmin.SellerView;
import com.maxsolch.shop.seller.app.SellerLimitJobs;
import com.maxsolch.shop.seller.domain.SellerRule;
import com.maxsolch.shop.staff.app.AdminStepUp;
import com.maxsolch.shop.staff.app.ClientInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Two sellers over a real database: whose cashier takes the money of an order, and whose turnover it becomes. */
class TwoSellersIT extends AbstractMysqlIT {

    private static final String FIRST = UuidUtil.toString(CashierAccount.firstId());
    private static final String TOKEN1 = "server-token-000000000000001";
    private static final String TOKEN2 = "second-token-000000000000002";
    private static final ClientInfo ADMIN = new ClientInfo("127.0.0.1", null);
    private static final AtomicLong BUYERS = new AtomicLong(System.currentTimeMillis() + 5_000_000);

    @MockitoBean MonobankConnections connections;
    @MockitoBean AdminStepUp stepUp;
    @Autowired Checkout checkout;
    @Autowired CashierAdmin cashiers;
    @Autowired CashierKeys keys;
    @Autowired OnlinePaymentService payments;
    @Autowired OnlineRefunds refunds;
    @Autowired OrderSellers orderSellers;
    @Autowired OrderMerge merges;
    @Autowired OrderPayments orderPayments;
    @Autowired SellerLimitJobs limits;
    @Autowired SellerAdmin sellers;
    @Autowired NpAccountAdmin cabinets;
    @Autowired DeliveryProperties np;
    @Autowired ObjectMapper json;

    private final MonobankGateway mono1 = gateway("m1");
    private final MonobankGateway mono2 = gateway("m2");
    private NpStub stub;
    private String second;

    private static MonobankGateway gateway(String merchant) {
        MonobankGateway g = mock(MonobankGateway.class);
        AtomicLong n = new AtomicLong();
        when(g.isEnabled()).thenReturn(true);
        when(g.details()).thenReturn(new MonobankGateway.MerchantDetails(merchant, "ФОП " + merchant, "0"));
        when(g.createInvoice(any())).thenAnswer(x -> new MonobankGateway.CreatedInvoice(
                merchant + "-" + System.nanoTime() + n.incrementAndGet(), "https://pay/" + merchant));
        Set<String> closed = ConcurrentHashMap.newKeySet();
        doAnswer(x -> closed.add(x.getArgument(0))).when(g).remove(anyString());
        when(g.status(anyString())).thenAnswer(x -> status(x.getArgument(0),
                closed.contains(x.<String>getArgument(0)) ? PaymentInvoice.EXPIRED : PaymentInvoice.CREATED, null));
        return g;
    }

    private static MonobankInvoiceStatus status(String invoice, String status, Long amount) {
        return new MonobankInvoiceStatus(invoice, status, null, null, amount, 980, amount, null, null, null, null, null);
    }

    @BeforeEach
    void two() throws Exception {
        MonobankGateway off = mock(MonobankGateway.class);
        when(connections.api(ArgumentMatchers.isNull())).thenReturn(off);
        when(connections.api(TOKEN1)).thenReturn(mono1);
        when(connections.api(TOKEN2)).thenReturn(mono2);
        when(connections.serverToken()).thenReturn(TOKEN1);
        stub = new NpStub();
        DeliveryProperties.NovaPoshta p = np.getNovaposhta();
        p.setApiKey("firstcabinetkey0000000000000001");
        p.setApiUrl(stub.url() + "/json/");
        p.setMinGapMs(0);
        stub.answer("Counterparty.getCounterparties", "[{\"Ref\":\"cp2\",\"Description\":\"Sender 2\","
                + "\"OwnershipFormDescription\":\"\",\"CounterpartyType\":\"PrivatePerson\"}]");
        stub.answer("Counterparty.getCounterpartyContactPersons",
                "[{\"Ref\":\"contact2\",\"Description\":\"Contact 2\",\"Phones\":\"380670000002\"}]");
        second = cabinets.add("Второй", "secondcabinetkey000000000000002").accounts().stream()
                .filter(a -> a.name().equals("Второй")).findFirst().orElseThrow().id();
        sender(FIRST, "1");
        sender(second, "2");
        jdbc.update("UPDATE orders SET archived_at = NOW() WHERE archived_at IS NULL");
        jdbc.update("UPDATE order_money_movements SET occurred_at = occurred_at - INTERVAL 2 YEAR "
                + "WHERE occurred_at > NOW() - INTERVAL 1 YEAR"); // and their money
    }

    @AfterEach
    void one() {
        sellers.setRule(SellerRule.FIXED, 0);
        jdbc.update("UPDATE orders SET seller_id = NULL");
        jdbc.update("UPDATE payment_invoices SET seller_id = NULL");
        jdbc.update("DELETE FROM cashiers WHERE key_source <> 'ENV'");
        jdbc.update("DELETE FROM seller_years");
        jdbc.update("DELETE FROM shop_settings WHERE setting_key LIKE 'system.seller.limit%'");
        jdbc.update("UPDATE sellers SET main = NULL, share = 0");
        jdbc.update("DELETE FROM sellers WHERE id <> ?", (Object) CashierAccount.firstId());
        jdbc.update("UPDATE sellers SET main = 1");
        jdbc.update("DELETE FROM np_accounts WHERE id <> ?", (Object) CashierAccount.firstId());
        jdbc.update("UPDATE np_accounts SET creating = 1, sender_json = NULL");
        np.getNovaposhta().setApiKey("");
        stub.close();
    }

    private void sender(String id, String n) throws Exception {
        jdbc.update("UPDATE np_accounts SET sender_json = ? WHERE id = ?", json.writeValueAsString(new SenderConfig("cp" + n,
                "Sender " + n, "PrivatePerson", "contact" + n, "Contact " + n, "38067000000" + n,
                List.of(new Contact("contact" + n, "Contact " + n, "38067000000" + n)),
                List.of(new SenderWarehouse("branch" + n, n, "№" + n, "city" + n, "Харків")), "branch" + n,
                Instant.now())), UuidUtil.toBytes(id));
    }

    private byte[] order(long price) {
        long buyer = BUYERS.incrementAndGet();
        return checkout.createOrder(checkout(buyer, "+38050" + String.format("%07d", buyer % 10_000_000),
                product(price, 5), 1)).getId();
    }

    private String sellerOf(byte[] order) {
        return jdbc.queryForObject("SELECT bin_to_uuid(seller_id) FROM orders WHERE id = ?", String.class, (Object) order);
    }

    private String pay(byte[] order) {
        return payments.start(order, OnlinePaymentService.ReturnTo.SITE, "uk").invoiceId();
    }

    private SellerView view(String id) {
        return sellers.overview().sellers().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void withoutItsOwnCashierASellerIsPaidThroughTheFirst() {
        cabinets.select(second);
        byte[] order = order(500_00);
        assertThat(sellerOf(order)).isEqualTo(second);

        String invoice = pay(order);

        assertThat(invoice).startsWith("m1-");
        payments.applyWebhook(FIRST, status(invoice, PaymentInvoice.SUCCESS, 500_00L));
        // The money is the first one's turnover, whoever sends the parcel…
        assertThat(view(FIRST).receivedMinor()).isEqualTo(500_00);
        assertThat(view(second).receivedMinor()).isZero();
        // …and does not tie the order to either of them.
        assertThat(sellerOfAfter(order, FIRST)).isEqualTo(FIRST);
    }

    private String sellerOfAfter(byte[] order, String to) {
        orderSellers.change(UuidUtil.toString(order), to);
        return sellerOf(order);
    }

    @Test
    void theSellersOwnCashierTakesRefundsAndCountsItsMoney() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        cabinets.select(second);
        byte[] order = order(700_00);

        String invoice = pay(order);

        ArgumentCaptor<MonobankGateway.CreateInvoice> sent = ArgumentCaptor.forClass(MonobankGateway.CreateInvoice.class);
        verify(mono2).createInvoice(sent.capture());
        verify(mono1, never()).createInvoice(any());
        assertThat(sent.getValue().webHookUrl()).endsWith("/api/payments/mono/webhook/" + second);

        // The first merchant cannot speak for the second one's invoice.
        payments.applyWebhook(FIRST, status(invoice, PaymentInvoice.SUCCESS, 700_00L));
        assertThat(longOf("received_minor", order)).isZero();
        payments.applyWebhook(second, status(invoice, PaymentInvoice.SUCCESS, 700_00L));
        assertThat(longOf("received_minor", order)).isEqualTo(700_00);
        assertThat(view(second).receivedMinor()).isEqualTo(700_00);
        assertThat(view(FIRST).receivedMinor()).isZero();

        assertThatThrownBy(() -> orderSellers.change(UuidUtil.toString(order), FIRST)).hasMessageContaining("уже оплачен");
        refunds.refund(order, invoice, null);
        verify(mono2).cancel(ArgumentMatchers.eq(invoice), any(), any(), any());
        verify(mono1, never()).cancel(any(), any(), any(), any());
        assertThatThrownBy(() -> cabinets.close(second)).isInstanceOf(DomainException.class);
    }

    @Test
    void anOpenPageIsClosedBeforeTheOrderChangesHands() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        byte[] order = order(300_00);
        String old = pay(order);

        orderSellers.change(UuidUtil.toString(order), second);

        verify(mono1).remove(old);
        assertThat(sellerOf(order)).isEqualTo(second);
        assertThat(pay(order)).startsWith("m2-");
    }

    @Test
    void anErasedCashierTakesNothingInsteadOfPayingAnother() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        cabinets.select(second);
        byte[] order = order(300_00);
        String open = pay(order);
        assertThatThrownBy(() -> cashiers.eraseToken(second, "123456", ADMIN)).hasMessageContaining("сейчас платят");
        payments.applyWebhook(second, status(open, PaymentInvoice.EXPIRED, null));

        cashiers.eraseToken(second, "123456", ADMIN);

        assertThatThrownBy(() -> pay(order)).isInstanceOf(DomainException.Conflict.class);
        verify(mono1, never()).createInvoice(any());
        assertThat(view(second).notReady()).contains("monobank");
        // Only the same merchant comes back: refunds of its invoices need it.
        MonobankGateway other = gateway("m3");
        when(connections.api("other-token-0000000000000003")).thenReturn(other);
        assertThatThrownBy(() -> cashiers.setToken(second, "other-token-0000000000000003", "1", ADMIN))
                .hasMessageContaining("другого мерчанта");
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        assertThat(pay(order)).startsWith("m2-");
    }

    @Test
    void theTokenIsGuardedAndNeverShown() {
        assertThatThrownBy(() -> cashiers.setToken(second, TOKEN1, "1", ADMIN)).hasMessageContaining("Основной");
        assertThatThrownBy(() -> cashiers.setToken(FIRST, TOKEN2, "1", ADMIN)).hasMessageContaining("на сервере");
        doThrow(new DomainException.BadRequest(com.maxsolch.shop.staff.domain.StaffError.BAD_CODE)).when(stepUp)
                .require(ArgumentMatchers.eq("000000"), any(), any());
        assertThatThrownBy(() -> cashiers.setToken(second, TOKEN2, "000000", ADMIN)).isInstanceOf(DomainException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cashiers", Long.class)).isEqualTo(1);

        cashiers.setToken(second, TOKEN2, "123456", ADMIN);

        assertThat(cashiers.list().toString()).doesNotContain(TOKEN1).doesNotContain(TOKEN2).contains("0002");
        assertThat(jdbc.queryForObject("SELECT sealed_key FROM cashiers WHERE seller_id = ?", String.class,
                (Object) UuidUtil.toBytes(second))).doesNotContain(TOKEN2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_log WHERE details LIKE ?", Long.class,
                "%" + TOKEN2 + "%")).isZero();
        assertThatThrownBy(() -> cabinets.delete(second)).hasMessageContaining("касса");
        jdbc.update("UPDATE cashiers SET sealed_key = 'broken' WHERE key_source = 'SEALED'");
        assertThat(cashiers.list()).filteredOn(c -> c.sellerId().equals(second)).noneMatch(CashierAdmin.CashierView::working);
    }

    @Test
    void newOrdersAreSplitByTurnoverAndRespectTheLimit() {
        sellers.setPlan(FIRST, new PlanRequest(50, null, 0));
        sellers.setPlan(second, new PlanRequest(50, 2000_00L, 500_00));
        assertThatThrownBy(() -> sellers.setRule(SellerRule.TURNOVER, 0)).hasMessageContaining("monobank");
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        sellers.setRule(SellerRule.TURNOVER, 100_00);
        long before = view(FIRST).receivedMinor() - view(second).receivedMinor();
        assertThat(before).isGreaterThanOrEqualTo(0);

        byte[] a = order(1000_00);
        byte[] b = order(1000_00);

        assertThat(List.of(sellerOf(a), sellerOf(b))).contains(second);
        // 2000 less 500 outside, 1000 open and 100 kept free: 400 left, so a 1000 order never fits there again.
        assertThat(view(second).leftMinor()).isEqualTo(500_00);
        for (int i = 0; i < 3; i++) {
            assertThat(sellerOf(order(1000_00))).isEqualTo(FIRST);
        }
        assertThat(view(second).toShip()).isEqualTo(1);
    }

    @Test
    void theOldMainSellersOrdersMoveTogetherExceptThePaidOnes() {
        byte[] free = order(100_00);
        byte[] paid = order(200_00);
        payments.applyWebhook(FIRST, status(pay(paid), PaymentInvoice.SUCCESS, 200_00L));
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        cabinets.select(second);
        assertThat(sellerOf(free)).isEqualTo(FIRST);

        OrderSellers.Moved moved = orderSellers.moveUnshipped(FIRST, second);

        assertThat(moved.moved()).isEqualTo(1);
        assertThat(moved.stayed()).singleElement().asString().contains("уже оплачен");
        assertThat(sellerOf(free)).isEqualTo(second);
        assertThat(sellerOf(paid)).isEqualTo(FIRST);
    }

    /** The order as the shop changes its sum: straight in the database, the guards of the sum are tested elsewhere. */
    private void total(byte[] order, long minor) {
        jdbc.update("UPDATE orders SET total_minor = ? WHERE id = ?", minor, order);
    }

    @Test
    void theRestIsPaidWhereTheOrderWasPaidBefore() {
        cabinets.select(second);
        byte[] order = order(500_00);
        payments.applyWebhook(FIRST, status(pay(order), PaymentInvoice.SUCCESS, 500_00L));
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        total(order, 650_00);

        assertThat(pay(order)).startsWith("m1-");
    }

    @Test
    void moneyOfAMergedOrderHoldsTheOneItLivesIn() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        long buyer = BUYERS.incrementAndGet();
        String phone = "+38050" + String.format("%07d", buyer % 10_000_000);
        byte[] paid = checkout.createOrder(checkout(buyer, phone, product(200_00, 5), 1)).getId();
        byte[] target = checkout.createOrder(checkout(buyer, phone, product(300_00, 5), 1)).getId();
        payments.applyWebhook(FIRST, status(pay(paid), PaymentInvoice.SUCCESS, 200_00L));

        merges.merge(target, paid, false, false, null, "admin");

        assertThatThrownBy(() -> orderSellers.change(UuidUtil.toString(target), second)).hasMessageContaining("уже оплачен");
        assertThat(pay(target)).startsWith("m1-");
    }

    @Test
    void aTransferKeepsTheOrderWithWhoeverGotIt() {
        byte[] order = order(400_00);
        orderPayments.markPaid(order, 400_00);

        assertThatThrownBy(() -> orderSellers.change(UuidUtil.toString(order), second))
                .hasMessageContaining("не через monobank");
    }

    @Test
    void aPaymentThatArrivedWhileItsPageWasBeingClosedIsNotAskedForAgain() {
        byte[] order = order(300_00);
        String old = pay(order);
        total(order, 400_00);
        when(mono1.status(old)).thenReturn(status(old, PaymentInvoice.SUCCESS, 300_00L));

        pay(order);

        ArgumentCaptor<MonobankGateway.CreateInvoice> sent = ArgumentCaptor.forClass(MonobankGateway.CreateInvoice.class);
        verify(mono1, times(2)).createInvoice(sent.capture());
        assertThat(sent.getValue().amount()).isEqualTo(100_00);
    }

    @Test
    void aPageOfAnotherCashierThatWouldNotCloseStopsTheNewOne() {
        cabinets.select(second);
        byte[] order = order(300_00);
        String old = pay(order);
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        doThrow(new MonobankGateway.MonobankException(503, "DOWN", "bank is down")).when(mono1).remove(old);

        assertThatThrownBy(() -> pay(order)).isInstanceOf(DomainException.Conflict.class);
        verify(mono2, never()).createInvoice(any());
    }

    @Test
    void aRefusedCardLeavesThePageOfAnotherCashierToBeClosed() {
        cabinets.select(second);
        byte[] order = order(300_00);
        String old = pay(order);
        when(mono1.status(old)).thenReturn(status(old, PaymentInvoice.FAILURE, null)); // stays so once removed, too
        payments.applyWebhook(FIRST, status(old, PaymentInvoice.FAILURE, null));
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        doThrow(new MonobankGateway.MonobankException(503, "DOWN", "bank is down")).doNothing().when(mono1).remove(old);

        assertThatThrownBy(() -> pay(order)).isInstanceOf(DomainException.Conflict.class);
        assertThat(pay(order)).startsWith("m2-");
    }

    @Test
    void aSellerWhoseCashierLostItsTokenDoesNotBecomeTheMainOne() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        jdbc.update("UPDATE cashiers SET sealed_key = NULL, key_source = 'NONE' WHERE key_source = 'SEALED'");

        assertThatThrownBy(() -> cabinets.select(second)).hasMessageContaining("нет рабочего токена");

        assertThat(view(FIRST).main()).isTrue();
        assertThat(cabinets.list().accounts()).filteredOn(a -> a.creating()).singleElement()
                .matches(a -> a.id().equals(FIRST));
    }

    @Test
    void anInvoiceOfATokenChangedMeanwhileIsClosedAndNotSaved() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        cabinets.select(second);
        byte[] order = order(300_00);
        when(mono2.createInvoice(any())).thenAnswer(x -> {
            jdbc.update("UPDATE cashiers SET sealed_key = NULL, key_source = 'NONE' WHERE key_source = 'SEALED'");
            return new MonobankGateway.CreatedInvoice("m2-late", "https://pay/late");
        });

        assertThatThrownBy(() -> pay(order)).isInstanceOf(DomainException.Conflict.class);

        verify(mono2).remove("m2-late");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_invoices WHERE external_id = 'm2-late'", Long.class)).isZero();
    }

    @Test
    void aPageWithARefusedCardStillNeedsItsToken() {
        cashiers.setToken(second, TOKEN2, "123456", ADMIN);
        cabinets.select(second);
        payments.applyWebhook(second, status(pay(order(300_00)), PaymentInvoice.FAILURE, null));

        assertThatThrownBy(() -> cashiers.eraseToken(second, "123456", ADMIN)).hasMessageContaining("сейчас платят");
    }

    @Test
    void whatTheOldVersionLeftBehindDoesNotMoveOrBreakTheSwitch() {
        byte[] sellerless = order(100_00);
        jdbc.update("UPDATE orders SET seller_id = NULL WHERE id = ?", (Object) sellerless);
        jdbc.update("DELETE FROM sellers WHERE id = ?", (Object) UuidUtil.toBytes(second));

        cabinets.select(second);

        assertThat(sellerOf(sellerless)).isEqualTo(FIRST);
        assertThat(view(second).main()).isTrue();
        assertThat(sellerOf(order(100_00))).isEqualTo(second);
    }

    @Test
    void whatIsStillToBePaidOnlineIsExpectedByTheCashierThatWillTakeIt() {
        cabinets.select(second);
        order(500_00);
        assertThat(view(FIRST).expectedMinor()).isEqualTo(500_00);
        assertThat(view(second).expectedMinor()).isZero();
        assertThat(view(second).toShip()).isEqualTo(1);

        cashiers.setToken(second, TOKEN2, "123456", ADMIN);

        assertThat(view(FIRST).expectedMinor()).isZero();
        assertThat(view(second).expectedMinor()).isEqualTo(500_00);
    }

    @Test
    void whatIsLeftOfAPartlyRefusedParcelIsStillExpected() {
        byte[] order = order(1000_00);
        jdbc.update("UPDATE orders SET status = 'SHIPPED', return_status = 'IN_TRANSIT', uncollected_minor = 40000 WHERE id = ?",
                (Object) order);
        assertThat(view(FIRST).expectedMinor()).isEqualTo(600_00);

        jdbc.update("UPDATE orders SET uncollected_minor = 0 WHERE id = ?", (Object) order);

        assertThat(view(FIRST).expectedMinor()).isZero();
    }

    /** The job holds its lock for a minute after a run. */
    private void checkLimits() {
        jdbc.update("UPDATE shedlock SET lock_until = '2020-01-01' WHERE name = 'SellerLimitJobs.check'");
        limits.check();
    }

    @Test
    void theLimitNoticeIsRememberedAsSent() {
        sellers.setPlan(FIRST, new PlanRequest(1, 100L, 100));

        checkLimits();

        assertThat(jdbc.queryForObject("SELECT setting_value FROM shop_settings WHERE setting_key LIKE 'system.seller.limitWarned.%'",
                String.class)).isEqualTo("100");
    }

    @Test
    void aNewYearWithoutALimitIsNotSilent() {
        int year = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Kyiv")).getYear();
        String asked = "SELECT COUNT(*) FROM shop_settings WHERE setting_key = 'system.seller.limitAsked." + year + "." + FIRST.replace("-", "") + "'";
        checkLimits();
        assertThat(jdbc.queryForObject(asked, Long.class)).isZero();
        jdbc.update("INSERT INTO seller_years (seller_id, year, limit_minor) VALUES (?, ?, 100)", UuidUtil.toBytes(FIRST), year - 1);

        checkLimits();

        assertThat(jdbc.queryForObject(asked, Long.class)).isEqualTo(1);
    }
}
