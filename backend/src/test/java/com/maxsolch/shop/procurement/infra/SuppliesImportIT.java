package com.maxsolch.shop.procurement.infra;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V123–V127 over a database of the old «Поставки» section: a schema of its own at V118, invented batches, then the two
 * migrations. No Spring context. Needs a user that may create schemas: root of the test MySQL ({@code DB_ROOT_PASSWORD},
 * default as in CI and docs/INTEGRATION-TESTS.md).
 */
class SuppliesImportIT {

    private static final String PRODUCT = "11111111-1111-1111-1111-111111111111";

    private final String schema = "supplies_import_" + ProcessHandle.current().pid();
    private final JdbcTemplate server = new JdbcTemplate(source(""));
    private final JdbcTemplate db = new JdbcTemplate(source(schema));

    @BeforeEach
    void oldDatabase() {
        server.execute("DROP DATABASE IF EXISTS " + schema);
        server.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        migrateTo("112");
        db.update("INSERT INTO products (id, title, slug, price_minor, stock) VALUES (UUID_TO_BIN(?), 'Коврик', 'mat', 100000, 7)", PRODUCT);
        db.update("INSERT INTO suppliers (id, name) VALUES (1, 'Поставщик')");
        batch(5, "ARRIVED", "USD", "40.0000");
        batch(7, "ORDERED", "USD", "40.0000");
        batch(8, "CANCELLED", "USD", null);
        batch(9, "IN_TRANSIT", "UAH", null);
        item(51, 5, 3, 3, 333);
        item(52, 5, 4, null, 500);           // принята, но сколько приехало — не записано
        item(71, 7, 2, null, 1000);
        item(81, 8, 2, null, 1000);
        item(91, 9, 6, null, 15000);
        db.update("INSERT INTO stock_lots (id, product_id, kind, batch_item_id, qty_in, qty_left, unit_cost_minor)"
                + " VALUES (1, UUID_TO_BIN(?), 'BATCH', 51, 3, 1, 13320)", PRODUCT);
        db.update("INSERT INTO batch_expenses (id, batch_id, kind, amount_minor, currency) VALUES (1, 5, 'FREIGHT', 35000, 'UAH')");
        draft(21, 5L, "ACCEPTED", " ab-12 ", "900001,900002");
        draft(22, 7L, "ACCEPTED", "AB12", "");
        draft(23, 8L, "ACCEPTED", "AB 12", "900001");
    }

    @AfterEach
    void drop() {
        server.execute("DROP DATABASE IF EXISTS " + schema);
    }

    @Test
    void theOldSuppliesKeepTheirNumbersAndTheMoney() {
        List<Map<String, Object>> lots = db.queryForList("SELECT id, qty_in, qty_left, unit_cost_minor, batch_item_id FROM stock_lots");
        List<Map<String, Object>> items = db.queryForList("SELECT id, batch_id, qty_ordered, qty_arrived, unit_price_fx FROM preorder_batch_items");

        migrateTo("127");

        assertThat(strings("SELECT CONCAT_WS(' ', id, batch_id, phase, transport, freight_state) FROM supplies ORDER BY id"))
                .containsExactly("5 5 RECEIVED ORDERED INVOICED", "7 7 FIXED ORDERED UNKNOWN",
                        "8 8 CANCELLED ORDERED UNKNOWN", "9 9 FIXED IN_TRANSIT UNKNOWN");
        assertThat(db.queryForList("SELECT id, qty_in, qty_left, unit_cost_minor, batch_item_id FROM stock_lots")).isEqualTo(lots);
        assertThat(db.queryForList("SELECT id, batch_id, qty_ordered, qty_arrived, unit_price_fx FROM preorder_batch_items"))
                .isEqualTo(items);
        assertThat(count("SELECT stock FROM products WHERE id = UUID_TO_BIN('" + PRODUCT + "')")).isEqualTo(7);
        assertThat(count("SELECT COUNT(*) FROM notification_outbox")).isZero();
    }

    @Test
    void theNewSectionReadsEverythingTheImportWrote() throws Exception {
        migrateTo("127");

        assertThat(readable("SELECT details FROM supplies", SupplyDetails.class)).hasSize(4)
                .allSatisfy(d -> assertThat(d.legacyCreator()).isEqualTo("Админ · тесты"));
        assertThat(readable("SELECT file_manifest FROM supply_documents", SupplyPages.class)).hasSize(4);
        assertThat(readable("SELECT readings FROM supply_documents", Readings.class)).hasSize(4);
        assertThat(readable("SELECT evidence FROM supply_documents", OrderEvidence.class)).hasSize(4);
        assertThat(readable("SELECT facts FROM supply_lines", LineBasis.class)).hasSize(5);
        assertThat(readable("SELECT proof FROM supply_lines", LineProof.class)).hasSize(5);
        assertThat(readable("SELECT counts FROM supply_boxes", BoxCounts.class)).hasSize(1);
        assertThat(readable("SELECT discrepancies FROM supply_boxes", Discrepancies.class)).hasSize(1);
        assertThat(readable("SELECT price_checks FROM supply_boxes WHERE price_checks IS NOT NULL", PriceChecks.class)).hasSizeLessThan(2);
        assertThat(readable("SELECT result FROM supply_boxes", BoxResult.class)).hasSize(1);
        assertThat(readable("SELECT after_data FROM supply_events", SupplyChange.class)).hasSize(4);
    }

    /** As {@code SupplyJson} reads it: fields it does not know are skipped, a value of another kind is a failure. */
    private <T> List<T> readable(String sql, Class<T> type) throws Exception {
        ObjectMapper json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).findAndAddModules().build();
        List<T> out = new ArrayList<>();
        for (String text : strings(sql)) {
            out.add(json.readValue(text, type));
        }
        return out;
    }

    @Test
    void everyLineKeepsItsPriceAndAnUnknownArrivalIsNotGuessed() {
        migrateTo("127");

        assertThat(strings("SELECT CONCAT_WS(' ', legacy_item_id, qty_ordered, qty_received, qty_closed, net_uah_minor)"
                + " FROM supply_lines ORDER BY legacy_item_id"))
                .containsExactly("51 3 3 0 39960", "52 4 0 4 80000", "71 2 0 0 80000", "81 2 0 2", "91 6 0 0 90000");
        assertThat(strings("SELECT CONCAT_WS(' ', id, IF(supply_box_id IS NULL, 'open', 'box'), receipt_kind)"
                + " FROM preorder_batch_items ORDER BY id"))
                .containsExactly("51 box LEGACY", "52 box LEGACY", "71 open", "81 open", "91 open");
        assertThat(strings("SELECT CONCAT_WS(' ', supply_id, box_no, state) FROM supply_boxes")).containsExactly("5 1 LEGACY");
    }

    @Test
    void theLatestLiveDocumentOwnsTheOrderNumberAndLostPagesAreMarked() {
        migrateTo("127");

        assertThat(strings("SELECT CONCAT_WS(' ', supply_id, order_live) FROM supply_documents WHERE order_key IS NOT NULL ORDER BY supply_id"))
                .containsExactly("5 0", "7 1", "8 0");
        assertThat(count("SELECT COUNT(DISTINCT order_key) FROM supply_documents WHERE order_key IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT JSON_LENGTH(file_manifest, '$.files') FROM supply_documents WHERE supply_id = 5")).isEqualTo(2);
        assertThat(strings("SELECT JSON_EXTRACT(file_manifest, '$.files[0].missing') FROM supply_documents WHERE supply_id = 5"))
                .containsExactly("true");
        assertThat(strings("SELECT CONCAT_WS(' ', supply_id, version, event_type) FROM supply_events ORDER BY supply_id"))
                .containsExactly("5 0 IMPORTED", "7 0 IMPORTED", "8 0 IMPORTED", "9 0 IMPORTED");
    }

    @Test
    void anUnfinishedDraftStopsTheReleaseBeforeAnyChange() {
        draft(24, null, "REVIEW", null, "");

        assertThatThrownBy(() -> migrateTo("127")).isInstanceOf(FlywayException.class).hasMessageContaining("ck_supplies_v4_open_drafts");

        assertThat(count("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = '" + schema
                + "' AND table_name = 'supplies'")).isZero();
    }

    private void batch(long id, String status, String currency, String rate) {
        db.update("INSERT INTO preorder_batches (id, title, supplier_id, status, currency, fx_rate, created_by, arrived_at)"
                        + " VALUES (?, ?, 1, ?, ?, ?, 'Админ · тесты', IF(? = 'ARRIVED', '2026-11-01 10:00:00', NULL))",
                id, "Партия " + id, status, currency, rate, status);
    }

    private void item(long id, long batchId, int ordered, Integer arrived, long price) {
        db.update("INSERT INTO preorder_batch_items (id, batch_id, product_id, qty_ordered, qty_arrived, unit_price_fx)"
                + " VALUES (?, ?, UUID_TO_BIN(?), ?, ?, ?)", id, batchId, PRODUCT, ordered, arrived, price);
    }

    private void draft(long id, Long batchId, String status, String docNo, String files) {
        db.update("INSERT INTO supply_drafts (id, admin_id, status, step, title, file_ids, state, batch_id, created_at, updated_at)"
                        + " VALUES (?, 1, ?, 'DONE', 'Черновик', ?, JSON_OBJECT('doc', JSON_OBJECT('docNo', ?)), ?, NOW(6), NOW(6))",
                id, status, files, docNo, batchId);
    }

    private List<String> strings(String sql) {
        return db.queryForList(sql, String.class);
    }

    private long count(String sql) {
        return db.queryForObject(sql, Long.class);
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(db.getDataSource()).locations("classpath:db/migration").target(version).load().migrate();
    }

    private static DriverManagerDataSource source(String schema) {
        return new DriverManagerDataSource("jdbc:mysql://" + env("DB_HOST", "127.0.0.1") + ":" + env("DB_PORT", "3306") + "/" + schema
                + "?allowPublicKeyRetrieval=true&useSSL=false&characterEncoding=UTF-8", "root", env("DB_ROOT_PASSWORD", "rootpw"));
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }
}
