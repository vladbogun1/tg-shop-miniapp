package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.catalog.domain.Category;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.infra.CategoryRepository;
import com.maxsolch.shop.delivery.app.ParcelSizeService.CartLine;
import com.maxsolch.shop.delivery.domain.Parcel;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderSource;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V136 on a real MySQL: the box prices, and the cart keys the migration counts in SQL from earlier packings are the
 * very keys {@link PackingHabits} looks up.
 */
class NpPackingHabitsIT extends AbstractMysqlIT {

    @Autowired PackingHabits habits;
    @Autowired Checkout checkout;
    @Autowired CategoryRepository categories;

    private String keyboards;
    private Product keyboard;
    private Product coaster;
    private Product loose;

    @BeforeEach
    void goods() {
        keyboards = "it-kb-" + UUID.randomUUID();
        keyboard = inCategory(keyboards);
        coaster = inCategory("glaydy");
        loose = product(100_00, 50);
        jdbc.update("DELETE FROM np_packing_memory WHERE goods_sig LIKE 'cart:%' OR goods_sig LIKE 'kind:%'");
    }

    private Product inCategory(String slug) {
        byte[] id = jdbc.query("SELECT id FROM categories WHERE slug = ?", (rs, i) -> rs.getBytes(1), slug).stream()
                .findFirst().orElseGet(() -> {
                    Category c = new Category();
                    c.setName("IT " + slug);
                    c.setSlug(slug);
                    return categories.save(c).getId();
                });
        Product p = product(100_00, 50);
        jdbc.update("UPDATE products SET category_id = ? WHERE id = ?", id, p.getId());
        return p;
    }

    private byte[] box(String code) {
        return jdbc.queryForObject("SELECT id FROM np_boxes WHERE code = ?", byte[].class, code);
    }

    private byte[] packed(String boxCode, Integer height, CreateOrderCommand.Line... lines) {
        byte[] order = checkout.createAdminOrder(new CreateOrderCommand(null, null, null, List.of(lines),
                "Іваненко Олег", "+380671112233", null, null, "NOVA_POSHTA", "city-ref-1", "Київ", "wh-ref-1",
                "Відділення №1", paymentOptionId, OrderSource.ADMIN, null, null), 0,
                OrderMoneyMovement.Channel.CASH, "it", null).getId();
        jdbc.update("INSERT INTO order_shipments (id, order_id, origin, ttn, stage, active, box_id, box_height_mm,"
                        + " box_confirmed_at) VALUES (?, ?, 'MANUAL', ?, 'RECEIVED', 1, ?, ?, NOW())",
                UuidUtil.randomBytes(), order, "it" + System.nanoTime(), box(boxCode), height);
        return order;
    }

    private static CreateOrderCommand.Line line(Product p, int qty) {
        return new CreateOrderCommand.Line(UuidUtil.toString(p.getId()), null, qty);
    }

    private static CartLine cart(Product p, int qty) {
        return new CartLine(UuidUtil.toString(p.getId()), null, qty);
    }

    private void backfill() throws Exception {
        String sql = new ClassPathResource("db/migration/V136__np_estimate_accuracy.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String insert = sql.substring(sql.indexOf("-- backfill:start"), sql.indexOf("-- backfill:end"));
        jdbc.execute(insert.strip().replaceAll(";$", ""));
    }

    private int uses(String key) {
        return jdbc.queryForList("SELECT uses FROM np_packing_memory WHERE goods_sig = ?", Integer.class, key).stream()
                .mapToInt(Integer::intValue).sum();
    }

    @Test
    void theBoxPricesAreTheOnesNovaPoshtaCharges() {
        Map<String, Long> prices = new java.util.HashMap<>();
        jdbc.query("SELECT code, pack_minor FROM np_boxes WHERE code IS NOT NULL",
                rs -> { prices.put(rs.getString(1), rs.getLong(2)); });
        assertThat(prices).containsEntry("np-1", 1500L).containsEntry("np-2", 5000L).containsEntry("np-3", 5000L)
                .containsEntry("np-5", 5000L).containsEntry("np-10", 5000L).containsEntry("np-30", 11000L)
                .containsEntry("np-bag-1", 0L).containsEntry("np-bag-s", 0L).containsEntry("np-bag-l", 0L);
    }

    @Test
    void theMigrationCountsTheSameKeysAsTheCode() throws Exception {
        byte[] first = packed("np-2", 90, line(keyboard, 2), line(coaster, 1), line(loose, 1));
        packed("np-2", 90, line(keyboard, 2), line(loose, 1));
        jdbc.update("INSERT INTO order_items (order_id, product_id, title_snapshot, price_minor_snapshot, quantity, gift)"
                + " VALUES (?, ?, 'IT gift', 0, 1, 1)", first, inCategory("it-gift-" + UUID.randomUUID()).getId());

        backfill();

        assertThat(uses(PackingHabits.exactKey(List.of(cart(loose, 1), cart(coaster, 1), cart(keyboard, 2))))).isEqualTo(1);
        assertThat(uses(PackingHabits.exactKey(List.of(cart(keyboard, 2), cart(loose, 1))))).isEqualTo(1);
        // The coaster and the gift do not make another kind: both orders are «two keyboards and one without a category».
        assertThat(uses(PackingHabits.kindKey(Map.of(keyboards, 2, "-", 1)))).isEqualTo(2);
    }

    @Test
    void variantsAreTellingApart() throws Exception {
        byte[] order = packed("np-2", 90, line(keyboard, 1));
        byte[] variant = UuidUtil.randomBytes();
        jdbc.update("UPDATE order_items SET variant_id = ? WHERE order_id = ?", variant, order);
        backfill();
        String id = UuidUtil.toString(keyboard.getId());
        assertThat(uses(PackingHabits.exactKey(List.of(new CartLine(id, UuidUtil.toString(variant), 1))))).isEqualTo(1);
        assertThat(uses(PackingHabits.exactKey(List.of(new CartLine(id, null, 1))))).isZero();
    }

    @Test
    void anOrderOfFlatGoodsOnlyKeepsItsCategory() throws Exception {
        packed("np-bag-s", 20, line(coaster, 7));
        backfill();
        assertThat(uses(PackingHabits.kindKey(Map.of("glaydy", 7)))).isEqualTo(1);
    }

    @Test
    void aCartNobodyBoughtYetGetsTheBoxOfItsKind() throws Exception {
        packed("np-2", 90, line(keyboard, 1));
        packed("np-2", 90, line(inCategory(keyboards), 1));
        Product fresh = inCategory(keyboards);
        Parcel before = habits.forCart(List.of(cart(fresh, 1)), NpServiceType.WAREHOUSE);

        backfill();

        Parcel after = habits.forCart(List.of(cart(fresh, 1)), NpServiceType.WAREHOUSE);
        assertThat(after.packMinor()).isEqualTo(5000);
        assertThat(after.heightMm()).isEqualTo(90);
        assertThat(after).isNotEqualTo(before);
    }

    @Test
    void theShownPriceIsStoredWithTheOrder() {
        byte[] order = checkout.createAdminOrder(new CreateOrderCommand(null, null, null, List.of(line(loose, 1)),
                "Іваненко Олег", "+380671112233", null, null, "NOVA_POSHTA", "city-ref-1", "Київ", "wh-ref-1",
                "Відділення №1", paymentOptionId, OrderSource.ADMIN, null, new CreateOrderCommand.NpDetails(null, null,
                null, null, null, null, null, null, 142_00L, 22_00L)), 0, OrderMoneyMovement.Channel.CASH, "it", null).getId();
        assertThat(jdbc.queryForMap("SELECT np_shown_minor, np_shown_fee_minor FROM orders WHERE id = ?", (Object) order))
                .containsEntry("np_shown_minor", 142_00L).containsEntry("np_shown_fee_minor", 22_00L);
    }
}
