package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.app.NpAccountAdmin.AccountView;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.Contact;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderConfig;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderWarehouse;
import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.OrderShipment;
import com.maxsolch.shop.delivery.domain.Parcel;
import com.maxsolch.shop.delivery.domain.ShipmentStage;
import com.maxsolch.shop.delivery.infra.DeliveryProperties;
import com.maxsolch.shop.delivery.infra.NpAccountRepository;
import com.maxsolch.shop.delivery.infra.OrderShipmentRepository;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.apache.pdfbox.Loader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two Nova Poshta cabinets over a real database and a real HTTP client: new waybills go to the chosen one, everything
 * about an old waybill goes to the one that made it.
 */
class NpTwoCabinetsIT extends AbstractMysqlIT {

    private static final String KEY1 = "firstcabinetkey0000000000000001";
    private static final String KEY2 = "secondcabinetkey000000000000002";
    private static final String FIRST = UuidUtil.toString(NpAccount.firstId());

    private static final AtomicLong BUYERS = new AtomicLong(System.currentTimeMillis());

    @Autowired Checkout orders;
    @Autowired NpAccountAdmin admin;
    @Autowired NpAccounts accounts;
    @Autowired NpAccountRepository rows;
    @Autowired NpWaybillWriter writer;
    @Autowired ShipmentStore store;
    @Autowired ShipmentLabels labels;
    @Autowired ShipmentTrackingService tracking;
    @Autowired SaveAttempts attempts;
    @Autowired ShipmentCreation creation;
    @Autowired OrderShipmentRepository shipments;
    @Autowired DeliveryProperties props;
    @Autowired ShipmentEditing editing;
    @Autowired ShipmentBatch batch;

    private NpStub np;
    private String second;

    @BeforeEach
    void cabinets() throws Exception {
        np = new NpStub();
        DeliveryProperties.NovaPoshta p = props.getNovaposhta();
        p.setApiKey(KEY1);
        p.setApiUrl(np.url() + "/json/");
        p.setPrintUrl(np.url());
        p.setMinGapMs(0);
        p.setDryRun(false);
        for (String key : List.of(KEY1, KEY2)) {
            String n = key.equals(KEY1) ? "1" : "2";
            np.answer(key + ":Counterparty.getCounterparties", "[{\"Ref\":\"cp" + n + "\",\"Description\":\"Sender " + n
                    + "\",\"OwnershipFormDescription\":\"\",\"CounterpartyType\":\"PrivatePerson\"}]");
            np.answer(key + ":Counterparty.getCounterpartyContactPersons", "[{\"Ref\":\"contact" + n
                    + "\",\"Description\":\"Contact " + n + "\",\"Phones\":\"38067000000" + n + "\"}]");
        }
        ready(FIRST, "1");
        second = admin.add("Второй", " " + KEY2 + " ").accounts().stream()
                .filter(a -> a.name().equals("Второй")).findFirst().orElseThrow().id();
    }

    @AfterEach
    void restore() {
        jdbc.update("UPDATE np_accounts SET creating = NULL");
        jdbc.update("UPDATE np_accounts SET creating = 1, sender_json = NULL, name = 'Основной' WHERE id = ?",
                (Object) NpAccount.firstId());
        jdbc.update("DELETE FROM order_shipments WHERE np_ref LIKE 'doc-%'");
        jdbc.update("DELETE FROM np_save_attempts");
        jdbc.update("UPDATE orders SET seller_id = NULL");
        jdbc.update("DELETE FROM sellers WHERE id <> ?", (Object) NpAccount.firstId());
        jdbc.update("UPDATE sellers SET main = 1");
        jdbc.update("DELETE FROM np_accounts WHERE id <> ?", (Object) NpAccount.firstId());
        props.getNovaposhta().setApiKey("");
        np.close();
    }

    private void ready(String id, String n) {
        NpAccount a = rows.findById(UuidUtil.toBytes(id)).orElseThrow();
        accounts.setSender(a, new SenderConfig("cp" + n, "Sender " + n, "PrivatePerson", "contact" + n, "Contact " + n,
                "38067000000" + n, List.of(new Contact("contact" + n, "Contact " + n, "38067000000" + n)),
                List.of(new SenderWarehouse("branch" + n, n, "№" + n, "city" + n, "Харків")), "branch" + n,
                Instant.now()));
        rows.save(a);
    }

    private byte[] newOrder() {
        long buyer = BUYERS.incrementAndGet();
        return orders.createOrder(checkout(buyer, "+38050" + String.format("%07d", buyer % 10_000_000), product(1000_00, 5), 1))
                .getId();
    }

    private Prepared prepared(byte[] order, NpAccounts.Cabinet c) {
        String id = UuidUtil.toString(order);
        return new Prepared(id, id.substring(0, 8), "APPROVED", NpServiceType.WAREHOUSE, "city", "Харків", "wh", "№9",
                null, null, null, null, "380991090362", "Петренко", "Іван", null, new Parcel(1000, 200, 150, 100, "t"),
                1000_00, 1000_00, false, "Товари", LocalDate.now(), c, c.sender().warehouses().get(0), List.of(), List.of(),
                false, 0, null, null, null, null);
    }

    private OrderShipment waybill(byte[] order) {
        Prepared p = prepared(order, accounts.creating());
        return store.persistSafely(order, p, writer.saveOnce(p), null);
    }

    private AccountView view(String id) {
        return admin.list().accounts().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void anOldWaybillIsServedByItsOwnCabinetAfterTheSwitch() throws Exception {
        byte[] orderA = newOrder();
        OrderShipment a = waybill(orderA);
        assertThat(a.getNpAccountId()).isEqualTo(NpAccount.firstId());

        ready(second, "2");
        admin.select(second);
        byte[] orderB = newOrder();
        OrderShipment b = waybill(orderB);

        assertThat(UuidUtil.toString(b.getNpAccountId())).isEqualTo(second);
        NpStub.Call made = np.calls("InternetDocument.save").get(1);
        assertThat(made.key()).isEqualTo(KEY2);
        assertThat(made.props().path("Sender").asText()).isEqualTo("cp2");
        assertThat(made.props().path("SenderAddress").asText()).isEqualTo("branch2");

        writer.update(prepared(orderA, accounts.of(a)), a.getNpRef());
        assertThat(np.keys("InternetDocument.update")).containsExactly(KEY1);

        ShipmentCommands.Labels both = labels.labels(
                List.of(UuidUtil.toString(a.getOrderId()), UuidUtil.toString(b.getOrderId())), "100x100");
        assertThat(np.keys("print")).containsExactlyInAnyOrder(KEY1, KEY2);
        try (var pdf = Loader.loadPDF(both.pdf())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
        }

        tracking.refresh(orderA);
        tracking.refresh(orderB);
        assertThat(np.keys("TrackingDocument.getStatusDocuments")).containsExactly(KEY1, KEY2);

        writer.delete(a, "Отменить ТТН");
        assertThat(np.keys("InternetDocument.delete")).containsExactly(KEY1);
    }

    @Test
    void aWaybillLostInTheOldCabinetIsFoundThereAndStaysThere() {
        byte[] order = newOrder();
        String shortId = UuidUtil.toString(order).substring(0, 8);
        np.fail("InternetDocument.save", 503);
        assertThatThrownBy(() -> waybill(order)).isInstanceOf(DomainException.class);

        ready(second, "2");
        admin.select(second);
        np.fail("InternetDocument.save", 0);
        np.answer(KEY1 + ":InternetDocument.getDocumentList", "[{\"InfoRegClientBarcodes\":\"" + shortId
                + "\",\"IntDocNumber\":\"20459999999999\",\"Ref\":\"doc-lost\"}]");
        assertThat(attempts.ordersIn(NpAccount.firstId())).hasSize(1);
        OrderShipment s = waybill(order);

        assertThat(s.getTtn()).isEqualTo("20459999999999");
        assertThat(s.getNpAccountId()).isEqualTo(NpAccount.firstId());
        assertThat(s.getSenderWarehouseRef()).isNull();
        assertThat(np.keys("InternetDocument.save")).containsExactly(KEY1);
        assertThat(attempts.ordersIn(NpAccount.firstId())).isEmpty();
    }

    private void toNovaPoshta(byte[] order) {
        jdbc.update("UPDATE orders SET delivery_method = 'NOVA_POSHTA', np_service_type = 'WAREHOUSE', np_city_ref = 'city', "
                + "np_city_name = 'Харків', np_warehouse_ref = 'wh', np_warehouse_name = '№9', customer_name = 'Петренко Іван', "
                + "status = 'APPROVED' WHERE id = ?", (Object) order);
    }

    /** Found in the old cabinet, it gets the order's present data there and no second waybill appears. */
    @Test
    void aFoundWaybillIsBroughtInStepByTheCabinetThatMadeIt() {
        byte[] order = newOrder();
        toNovaPoshta(order);
        ShipmentCommands.Options o = ShipmentCommands.Options.fromBranch("branch1").allowingUnpaid();
        np.fail("InternetDocument.save", 503);
        assertThatThrownBy(() -> creation.create(order, o)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> admin.eraseKey(FIRST)).isInstanceOf(DomainException.class);
        ready(second, "2");
        admin.select(second);
        assertThatThrownBy(() -> admin.eraseKey(FIRST))
                .hasMessageContaining(UuidUtil.toString(order).substring(0, 8));
        np.fail("InternetDocument.save", 0);
        np.answer(KEY1 + ":InternetDocument.getDocumentList", "[{\"InfoRegClientBarcodes\":\""
                + UuidUtil.toString(order).substring(0, 8) + "\",\"IntDocNumber\":\"20459999999998\",\"Ref\":\"doc-found\"}]");

        OrderShipment s = creation.create(order, ShipmentCommands.Options.fromBranch("branch1").allowingUnpaid());

        assertThat(np.keys("InternetDocument.save")).containsExactly(KEY1);
        assertThat(np.keys("InternetDocument.update")).containsExactly(KEY1);
        assertThat(s.getNpAccountId()).isEqualTo(NpAccount.firstId());
        assertThat(s.getSenderWarehouseRef()).isEqualTo("branch1");
        assertThat(s.getSyncError()).isNull();
    }

    /** …and when NP does not take the update, the row says it was not checked. */
    @Test
    void aFoundWaybillThatCouldNotBeUpdatedSaysSo() {
        byte[] order = newOrder();
        toNovaPoshta(order);
        ShipmentCommands.Options o = ShipmentCommands.Options.defaults().allowingUnpaid();
        np.fail("InternetDocument.save", 503);
        assertThatThrownBy(() -> creation.create(order, o)).isInstanceOf(DomainException.class);
        np.fail("InternetDocument.update", 503);
        np.answer("InternetDocument.getDocumentList", "[{\"InfoRegClientBarcodes\":\""
                + UuidUtil.toString(order).substring(0, 8) + "\",\"IntDocNumber\":\"20459999999997\",\"Ref\":\"doc-found2\"}]");

        creation.create(order, o);

        assertThat(jdbc.queryForObject("SELECT sync_error FROM order_shipments WHERE np_ref = 'doc-found2'", String.class))
                .isEqualTo(ShipmentStore.RECOVERED);
    }

    /** Picking another main cabinet moves no placed order: a printed waybill is remade where the order belongs. */
    @Test
    void aPlacedOrderStaysWithItsCabinetAfterTheSwitch() {
        byte[] order = newOrder();
        toNovaPoshta(order);
        OrderShipment old = waybill(order);
        jdbc.update("UPDATE order_shipments SET printed_at = NOW() WHERE id = ?", (Object) old.getId());
        ready(second, "2");
        admin.select(second);

        editing.update(order, ShipmentCommands.Options.defaults().allowingUnpaid(), true);

        assertThat(np.keys("InternetDocument.save")).containsExactly(KEY1, KEY1);
    }

    /** «Создать для всех» across the cabinets: the picked branch is the main one's, the others send from their own. */
    @Test
    void aBatchSendsEveryOrderFromItsOwnCabinet() {
        byte[] first = newOrder();
        ready(second, "2");
        admin.select(second);
        byte[] later = newOrder();
        List.of(first, later).forEach(this::toNovaPoshta);
        jdbc.update("UPDATE orders SET payment_due_at = NULL WHERE id IN (?, ?)", first, later);

        List<ShipmentCommands.BatchResult> done = batch.createAll(
                List.of(UuidUtil.toString(first), UuidUtil.toString(later)), "branch2");

        assertThat(done).allMatch(ShipmentCommands.BatchResult::ok);
        assertThat(np.keys("InternetDocument.save")).containsExactlyInAnyOrder(KEY1, KEY2);
    }

    /** NP edits no printed waybill: the shop deletes it and makes a new one, in the cabinet of the order's seller. */
    @Test
    void aPrintedWaybillIsRemadeInTheCabinetOfTheSeller() {
        byte[] order = newOrder();
        toNovaPoshta(order);
        OrderShipment old = waybill(order);
        jdbc.update("UPDATE order_shipments SET printed_at = NOW() WHERE id = ?", (Object) old.getId());
        admin.close(second);
        admin.reopen(second);
        ready(second, "2");
        admin.select(second);
        jdbc.update("UPDATE orders SET seller_id = NULL WHERE id = ?", (Object) order);

        OrderShipment now = editing.update(order, ShipmentCommands.Options.defaults().allowingUnpaid(), true);

        assertThat(np.keys("InternetDocument.delete")).containsExactly(KEY1);
        assertThat(np.keys("InternetDocument.save")).containsExactly(KEY1, KEY2);
        assertThat(UuidUtil.toString(now.getNpAccountId())).isEqualTo(second);
        assertThat(now.getSenderWarehouseRef()).isEqualTo("branch2");
    }

    @Test
    void aBrokenCabinetDoesNotStopTheStatusesOfTheOther() {
        OrderShipment a = waybill(newOrder());
        ready(second, "2");
        admin.select(second);
        OrderShipment b = waybill(newOrder());
        np.fail(KEY2 + ":TrackingDocument.getStatusDocuments", 400);
        np.answer(KEY1 + ":TrackingDocument.getStatusDocuments", "[{\"Number\":\"" + a.getTtn()
                + "\",\"StatusCode\":\"5\",\"Status\":\"В дорозі\"}]");

        tracking.pollDue();

        assertThat(shipments.findById(a.getId()).orElseThrow().stageEnum()).isEqualTo(ShipmentStage.IN_TRANSIT);
        assertThat(shipments.findById(b.getId()).orElseThrow().getPollError()).isNotBlank();
    }

    @Test
    void theKeyIsEncryptedAndNeverShown() {
        Map<String, Object> row = jdbc.queryForMap("SELECT sealed_key, key_tail FROM np_accounts WHERE id = ?",
                (Object) UuidUtil.toBytes(second));
        assertThat((String) row.get("sealed_key")).isNotBlank().doesNotContain(KEY2);
        assertThat(row.get("key_tail")).isEqualTo("0002");
        assertThat(admin.list().toString()).doesNotContain(KEY2).doesNotContain(KEY1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_log WHERE details LIKE ?", Long.class,
                "%" + KEY2 + "%")).isZero();

        // Another row's key does not open: a sealed value cannot be moved between cabinets.
        jdbc.update("UPDATE np_accounts SET sealed_key = 'broken' WHERE id = ?", (Object) UuidUtil.toBytes(second));
        assertThat(view(second).keyState()).isEqualTo(NpAccountAdmin.KeyState.BROKEN);
        assertThat(view(second).notReady()).contains("ключа");
        assertThat(accounts.byId(UuidUtil.toBytes(second)).api().keyConfigured()).isFalse();
    }

    @Test
    void theGuardsKeepTheShopWorking() {
        // Not ready: no sending branch yet.
        assertThatThrownBy(() -> admin.select(second)).hasMessageContaining("отделения");
        assertThat(view(FIRST).creating()).isTrue();
        assertThatThrownBy(() -> admin.add("Третий", KEY2)).hasMessageContaining("уже добавлен");
        assertThatThrownBy(() -> admin.changeKey(second, KEY1)).hasMessageContaining("другого кабинета");
        assertThatThrownBy(() -> admin.add("Третий", "не ключ")).hasMessageContaining("не похоже");
        assertThatThrownBy(() -> admin.close(FIRST)).hasMessageContaining("создаёт новые ТТН");
        assertThatThrownBy(() -> admin.eraseKey(FIRST)).hasMessageContaining("создаёт новые ТТН");

        jdbc.update("UPDATE orders SET archived_at = NOW() WHERE archived_at IS NULL"); // of the other tests
        OrderShipment a = waybill(newOrder());
        ready(second, "2");
        admin.select(second);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM np_accounts WHERE creating = 1", Long.class)).isEqualTo(1);
        admin.close(FIRST);
        assertThatThrownBy(() -> admin.select(FIRST)).hasMessageContaining("закрыт");
        assertThatThrownBy(() -> admin.eraseKey(FIRST)).hasMessageContaining("ещё нужен");
        assertThatThrownBy(() -> admin.delete(FIRST)).hasMessageContaining("ещё нужен");
        assertThat(view(FIRST).inWork()).isPositive();
        assertThat(accounts.of(a).name()).isEqualTo("Основной");

        // Back to the first one, the second never made anything: it can go.
        admin.reopen(FIRST);
        admin.select(FIRST);
        assertThat(admin.delete(second).accounts()).extracting(AccountView::id).containsExactly(FIRST);
    }

    @Test
    void aRowOfThePreviousVersionBelongsToTheFirstCabinet() {
        OrderShipment a = waybill(newOrder());
        jdbc.update("UPDATE order_shipments SET np_account_id = NULL WHERE id = ?", (Object) a.getId());
        ready(second, "2");
        admin.select(second);
        OrderShipment old = shipments.findById(a.getId()).orElseThrow();
        assertThat(accounts.of(old).id()).isEqualTo(FIRST);
        assertThat(accounts.labels().apply(old)).isEqualTo("Основной");
        old.setOrigin(OrderShipment.ORIGIN_MANUAL);
        assertThat(accounts.of(old).id()).isEqualTo(second);
        assertThat(accounts.labels().apply(old)).isNull();
    }

    @Test
    void nothingIsSentForAnOrderThatHasJustChangedHands() {
        ready(second, "2");
        byte[] order = newOrder();
        jdbc.update("UPDATE orders SET seller_id = ? WHERE id = ?", UuidUtil.toBytes(second), order);

        assertThatThrownBy(() -> attempts.begin(order, NpAccount.firstId())).hasMessageContaining("другому ФОПу");

        assertThat(attempts.of(order)).isEmpty();
        attempts.begin(order, UuidUtil.toBytes(second));
        assertThat(attempts.of(order)).isPresent();
    }
}
