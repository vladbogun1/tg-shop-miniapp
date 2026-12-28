package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.error.ErrorCode;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxHead;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyCount;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptRow;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Kind;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/** A box is counted blind, every retail price is agreed to, and then it is on the shelf once — or nothing of it is. */
class SupplyReceivingIT extends AbstractMysqlIT {

    private static final long FINANCE = 8_400_001L;
    private static final long OTHER = 8_400_002L;
    private static long nextUser = 9_950_000L + (long) (Math.random() * 40_000);

    @Autowired
    Supplies supplies;
    @Autowired
    SupplyEdits edits;
    @Autowired
    SupplyQueries queries;
    @Autowired
    SupplyFixing fixing;
    @Autowired
    SupplyBoxes boxes;
    @Autowired
    SupplyReceiving receiving;
    @MockitoBean
    AdminAccess rights;
    @MockitoBean
    SiteRevalidator site;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenAnswer(c -> c.<Long>getArgument(0) == FINANCE);
        as(FINANCE);
    }

    @AfterEach
    void nobody() {
        SecurityContextHolder.clearContext();
    }

    private static void as(long admin) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(admin, Role.ADMIN), null, List.of()));
    }

    private static UUID key() {
        return UUID.randomUUID();
    }

    private static void refused(ErrorCode with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    private static long id(SupplyView v) {
        return Long.parseLong(v.id());
    }

    private long version(SupplyView v) {
        return queries.one(id(v)).version();
    }

    /** @param unit what one costs, UAH */
    private record Bought(String goods, int qty, String unit) {
    }

    private SupplyView set(SupplyView seen, SupplyEdit field, String target, String value, String expected) {
        edits.edit(id(seen), key(), seen.version(), new EditCommand(field, target, value, expected));
        return queries.one(id(seen));
    }

    private SupplyView expected(Bought... goods) {
        SupplyView v = null;
        BigDecimal total = BigDecimal.ZERO;
        for (Bought b : goods) {
            NewLine l = new NewLine(v == null ? null : v.orders().getFirst().id(), "Товар " + key().toString().replaceAll("[-0-9]", ""), null, String.valueOf(b.qty()), null, b.goods());
            v = queries.one(v == null ? Long.parseLong(supplies.byHand(key(), l).id())
                    : Long.parseLong(edits.addLine(id(v), key(), v.version(), l).id()));
            total = total.add(new BigDecimal(b.unit()).multiply(BigDecimal.valueOf(b.qty())));
        }
        v = set(v, SupplyEdit.CURRENCY, v.orders().getFirst().id(), "UAH", v.orders().getFirst().fields().get(SupplyEdit.CURRENCY));
        for (int i = 0; i < goods.length; i++) {
            v = set(v, SupplyEdit.UNIT, v.orders().getFirst().positions().get(i).id(), goods[i].unit(), "");
        }
        v = set(v, SupplyEdit.TOTAL, v.orders().getFirst().id(), total.toPlainString(), "");
        v = set(v, SupplyEdit.FREIGHT, "supply", "FREE", "");
        assertThat(v.blockers()).as("%s", v.questions()).isEmpty();
        fixing.fix(id(v), key(), v.version());
        return queries.one(id(v));
    }

    private long open(SupplyView v) {
        boxes.open(id(v), key(), version(v), null);
        return Long.parseLong(queries.one(id(v)).boxes().getLast().id());
    }

    private void count(SupplyView v, long box, String goods, Integer counted, Integer again, int damaged) {
        boxes.count(id(v), box, key(), version(v), new SupplyCount(goods, goods.startsWith("?") ? "Незнакомая вещь" : null, counted, again, damaged, null));
    }

    private void agree(SupplyView v, long box, String goods, Way way, Long price) {
        receiving.confirmPrice(id(v), box, key(), version(v), new SupplyPriceChoice(goods, way, price, row(v, box, goods).price().seen()));
    }

    private SupplyReceiptRow row(SupplyView v, long box, String goods) {
        return receiving.compare(id(v), box, true).rows().stream().filter(r -> r.goods().equals(goods)).findFirst().orElseThrow();
    }

    private SupplyMutation post(SupplyView v, long box, boolean finished) {
        return receiving.post(id(v), box, key(), version(v), receiving.compare(id(v), box, finished).token(), finished);
    }

    private SupplyBox.State state(long box) {
        return SupplyBox.State.valueOf(jdbc.queryForObject("SELECT state FROM supply_boxes WHERE id = ?", String.class, box));
    }

    private Map<String, Object> batch(SupplyView v) {
        return jdbc.queryForMap("SELECT b.* FROM preorder_batches b JOIN supplies s ON s.batch_id = b.id WHERE s.id = ?", id(v));
    }

    private long priceOf(Product p) {
        return jdbc.queryForObject("SELECT price_minor FROM products WHERE id = ?", Long.class, (Object) p.getId());
    }

    private Product shown(long price, int... lots) {
        Product p = product(price, lots);
        jdbc.update("UPDATE products SET active = TRUE WHERE id = ?", (Object) p.getId());
        return p;
    }

    private long waiting(Product p) {
        long user = nextUser++;
        jdbc.update("INSERT INTO users (telegram_user_id, first_name) VALUES (?, ?)", user, "Ждёт");
        jdbc.update("INSERT INTO preorder_subscriptions (user_id, product_id, qty, status, source, created_at) VALUES (?, ?, 1, 'WAITING', 'MINIAPP', ?)",
                user, p.getId(), Timestamp.from(Instant.now().minusSeconds(60)));
        return user;
    }

    private String placeOf(long user) {
        return jdbc.queryForObject("SELECT CONCAT(status, ':', held_qty) FROM preorder_subscriptions WHERE user_id = ?", String.class, user);
    }

    @Test
    void anOrderComesInTwoBoxesAndEveryUnitHasItsOwnPurchase() {
        Product mouse = shown(190_000, 2);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "496.62"), new Bought(id(pad), 1, "100.00"));

        long first = open(v);
        assertThat(boxes.sheet(id(v), first).rows()).extracting("goods", "counted").containsExactlyInAnyOrder(tuple(id(mouse), null), tuple(id(pad), null));
        assertThat(boxes.open(id(v), key(), version(v), null).changed()).as("one box is counted at a time").isFalse();
        count(v, first, id(mouse), 2, null, 0);
        refused(SupplyError.COUNT_INCOMPLETE, () -> receiving.compare(id(v), first, false));
        count(v, first, id(pad), 0, null, 0);

        SupplyReceiptPreview seen = receiving.compare(id(v), first, true);
        assertThat(List.of(seen.accepted(), seen.waiting(), seen.pricesLeft())).containsExactly(2, 2, 1);
        refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, () -> receiving.post(id(v), first, key(), version(v), seen.token(), true));
        assertThat(stockOf(mouse)).isEqualTo(2);

        assertThat(row(v, first, id(mouse)).price().suggestedMinor()).isEqualTo(99_000);
        agree(v, first, id(mouse), Way.MANUAL, 219_900L);
        assertThat(priceOf(mouse)).as("the shop changes with the receiving").isEqualTo(190_000);
        UUID k = key();
        long at = version(v);
        String token = receiving.compare(id(v), first, true).token();
        SupplyMutation done = receiving.post(id(v), first, k, at, token, true);
        assertThat(receiving.post(id(v), first, k, at, token, true)).as("a repeat is the same receiving").isEqualTo(done);

        assertThat(List.of(stockOf(mouse), lotsLeftOf(mouse), stockOf(pad))).containsExactly(4, 4, 0);
        assertThat(priceOf(mouse)).isEqualTo(219_900);
        assertThat(jdbc.queryForObject("SELECT i.unit_price_fx FROM stock_lots l JOIN preorder_batch_items i ON i.id = l.batch_item_id WHERE l.product_id = ?", Long.class, (Object) mouse.getId()))
                .isEqualTo(49_662);
        assertThat(batch(v)).containsEntry("status", "ARRIVED");
        assertThat(queries.one(id(v)).phase()).isEqualTo(Supply.Phase.PARTIAL);
        refused(SupplyError.BOX_CLOSED, () -> count(v, first, id(mouse), 1, null, 0));

        long second = open(v);
        count(v, second, id(mouse), 1, null, 0);
        count(v, second, id(pad), 1, null, 0);
        refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, () -> post(v, second, false));
        agree(v, second, id(mouse), Way.KEEP, null);
        agree(v, second, id(pad), Way.SUGGESTED, null);
        post(v, second, false);

        assertThat(List.of(stockOf(mouse), stockOf(pad))).containsExactly(5, 1);
        assertThat(priceOf(pad)).isEqualTo(20_000);
        SupplyView all = queries.one(id(v));
        assertThat(all.phase()).isEqualTo(Supply.Phase.RECEIVED);
        assertThat(all.boxes()).extracting(SupplyBoxHead::no, SupplyBoxHead::accepted, SupplyBoxHead::state)
                .containsExactly(tuple(1, 2, SupplyBox.State.POSTED), tuple(2, 2, SupplyBox.State.POSTED));
        assertThat(jdbc.queryForList("SELECT unit_from FROM preorder_batch_items WHERE product_id = ? ORDER BY unit_from", Integer.class, (Object) mouse.getId()))
                .containsExactly(1, 3);
        refused(SupplyError.WRONG_PHASE, () -> boxes.open(id(v), key(), all.version(), null));
    }

    @Test
    void aPriceIsAgreedToOnlyWhileWhatItStandsOnIsTheSame() {
        Product p = shown(190_000, 1);
        SupplyView v = expected(new Bought(id(p), 3, "500.00"));
        long box = open(v);
        count(v, box, id(p), 2, null, 0);
        refused(SupplyError.VALIDATION, () -> agree(v, box, id(p), Way.MANUAL, 0L));
        refused(SupplyError.VALIDATION, () -> agree(v, box, id(p), Way.MANUAL, null));
        refused(SupplyError.VALIDATION, () -> agree(v, box, id(p), Way.MANUAL, -100L));
        refused(SupplyError.PRICE_BASIS_CHANGED, () -> receiving.confirmPrice(id(v), box, key(), version(v), new SupplyPriceChoice(id(p), Way.KEEP, null, "x")));

        agree(v, box, id(p), Way.KEEP, null);
        count(v, box, id(p), 3, null, 0);
        assertThat(row(v, box, id(p)).price().decision()).as("another number").isNull();
        refused(SupplyError.PRICE_BASIS_CHANGED, () -> post(v, box, true));

        agree(v, box, id(p), Way.KEEP, null);
        tx.executeWithoutResult(s -> products.findById(p.getId()).orElseThrow().reprice(200_000));
        tx.executeWithoutResult(s -> products.findById(p.getId()).orElseThrow().reprice(190_000));
        refused(SupplyError.PRICE_CHANGED, () -> post(v, box, true));
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(1, 1);
        assertThat(state(box)).isEqualTo(SupplyBox.State.COUNTING);
    }

    @Test
    void theOldPriceStaysOnlyWhileItIsAboveTheNewOne() {
        Product higher = shown(190_000);
        Product lower = shown(190_000);
        jdbc.update("UPDATE products SET compare_at_minor = 210000 WHERE id IN (?, ?)", higher.getId(), lower.getId());
        SupplyView v = expected(new Bought(id(higher), 1, "500.00"), new Bought(id(lower), 1, "500.00"));
        long box = open(v);
        count(v, box, id(higher), 1, null, 0);
        count(v, box, id(lower), 1, null, 0);
        agree(v, box, id(higher), Way.MANUAL, 220_000L);
        agree(v, box, id(lower), Way.MANUAL, 200_000L);
        post(v, box, true);

        assertThat(jdbc.queryForObject("SELECT compare_at_minor FROM products WHERE id = ?", Long.class, (Object) higher.getId())).isNull();
        assertThat(jdbc.queryForObject("SELECT compare_at_minor FROM products WHERE id = ?", Long.class, (Object) lower.getId())).isEqualTo(210_000);
    }

    @Test
    void whoDoesNotSeeTheFinancesReceivesWithoutThePurchase() {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        as(OTHER);
        long box = open(v);
        count(v, box, id(p), 1, null, 0);
        assertThat(row(v, box, id(p)).price()).satisfies(x -> {
            assertThat(x.suggestedMinor()).isNull();
            assertThat(x.unitMinor()).isNull();
        });
        refused(SupplyError.FINANCE_ONLY, () -> agree(v, box, id(p), Way.SUGGESTED, null));
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);
        assertThat(stockOf(p)).isEqualTo(1);
    }

    @Test
    void aShopThatChangedSinceTheCalculationIsShownAgain() {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long box = open(v);
        count(v, box, id(p), 1, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        String token = receiving.compare(id(v), box, true).token();
        long user = waiting(p);

        assertThat(catchThrowable(() -> receiving.post(id(v), box, key(), version(v), token, true)))
                .isInstanceOfSatisfying(DomainException.Conflict.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(SupplyError.PREVIEW_CHANGED);
                    assertThat(((SupplyReceiptPreview) e.getDetails().get("preview")).rows().getFirst().heldQty()).isEqualTo(1);
                });
        assertThat(stockOf(p)).isZero();
        post(v, box, true);

        assertThat(placeOf(user)).isEqualTo("HELD:1");
        assertThat(boxes.result(id(v), box).rows().getFirst().heldQty()).isEqualTo(1);
    }

    @Test
    void goodsNobodySeesAreKeptForNobody() {
        Product p = product(190_000);
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) p.getId());
        long user = waiting(p);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long box = open(v);
        count(v, box, id(p), 1, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);

        assertThat(stockOf(p)).isEqualTo(1);
        assertThat(placeOf(user)).isEqualTo("WAITING:0");
    }

    @Test
    void brokenExtraAndUnknownThingsNeverGetOnTheShelf() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        Product alien = shown(50_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "500.00"), new Bought(id(pad), 1, "100.00"));
        long box = open(v);
        count(v, box, id(mouse), 2, null, 1);
        count(v, box, id(pad), 3, null, 0);
        count(v, box, id(alien), 1, 1, 0);
        String unknown = "?" + key();
        count(v, box, unknown, 1, null, 0);

        SupplyReceiptPreview blind = receiving.compare(id(v), box, true);
        assertThat(blind.recount()).containsExactly(id(pad));
        assertThat(blind.token()).isNull();
        assertThat(blind.rows()).isEmpty();
        refused(SupplyError.COUNT_INCOMPLETE, () -> receiving.post(id(v), box, key(), version(v), null, true));
        count(v, box, id(pad), 3, 2, 0);
        assertThat(row(v, box, id(pad)).state()).isEqualTo(State.DISPUTED);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);

        assertThat(List.of(stockOf(mouse), stockOf(pad), stockOf(alien))).containsExactly(1, 0, 0);
        assertThat(lotsLeftOf(mouse)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT CONCAT(l.qty_in, ':', l.qty_left, ':', i.receipt_kind) FROM stock_lots l JOIN preorder_batch_items i "
                + "ON i.id = l.batch_item_id WHERE l.product_id = ?", String.class, (Object) mouse.getId())).containsExactlyInAnyOrder("1:1:NORMAL", "1:0:DAMAGED");
        assertThat(boxes.result(id(v), box).putAside()).extracting("goods", "kind", "qty").containsExactlyInAnyOrder(
                tuple(id(pad), Kind.DISPUTED, 3), tuple(id(alien), Kind.OTHER, 1), tuple(unknown, Kind.UNKNOWN, 1));
        assertThat(queries.one(id(v)).phase()).as("the pads are still expected").isEqualTo(Supply.Phase.PARTIAL);
    }

    @Test
    void variantsOfOneCardHaveOnePrice() {
        Product p = withVariants();
        String white = id(p) + "/" + variant(p, "White");
        String black = id(p) + "/" + variant(p, "Black");
        SupplyView v = expected(new Bought(white, 1, "500.00"), new Bought(black, 1, "700.00"));
        long box = open(v);
        count(v, box, white, 1, null, 0);
        count(v, box, black, 1, null, 0);
        assertThat(row(v, box, white).price().suggestedMinor()).as("by the dearest variant").isEqualTo(140_000);
        agree(v, box, white, Way.KEEP, null);
        agree(v, box, black, Way.MANUAL, 200_000L);
        refused(SupplyError.PRODUCT_PRICE_CONFLICT, () -> post(v, box, true));
        agree(v, box, white, Way.MANUAL, 200_000L);
        post(v, box, true);

        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(2, 2);
        assertThat(priceOf(p)).isEqualTo(200_000);
    }

    private Product withVariants() {
        Product p = shown(190_000);
        return tx.execute(s -> {
            Product managed = products.findById(p.getId()).orElseThrow();
            for (String name : List.of("White", "Black")) {
                ProductVariant v = new ProductVariant();
                v.attachTo(managed);
                v.rename(name);
                managed.getVariants().add(v);
            }
            return products.saveAndFlush(managed);
        });
    }

    private String variant(Product p, String name) {
        return jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM product_variants WHERE product_id = ? AND name = ?", String.class, p.getId(), name);
    }

    @Test
    void twoAdminsReceiveOneBoxOnce() throws Exception {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 2, "500.00"));
        long box = open(v);
        count(v, box, id(p), 2, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        long at = version(v);
        String token = receiving.compare(id(v), box, true).token();
        Callable<Object> once = () -> {
            as(FINANCE);
            try {
                return receiving.post(id(v), box, key(), at, token, true);
            } catch (DomainException e) {
                return e;
            }
        };
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> both = List.of(pool.submit(once), pool.submit(once));
            assertThat(List.of(both.get(0).get(), both.get(1).get())).filteredOn(SupplyMutation.class::isInstance).hasSize(1);
        }
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(2, 2);
    }

    @Test
    void aFailureLeavesNeitherThePriceNorTheGoods() {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 2, "500.00"));
        long box = open(v);
        count(v, box, id(p), 2, null, 0);
        agree(v, box, id(p), Way.MANUAL, 219_900L);
        doThrow(new IllegalStateException("сбой")).doNothing().when(site).allChanged();

        assertThat(catchThrowable(() -> post(v, box, true))).isInstanceOf(IllegalStateException.class);
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(0, 0);
        assertThat(priceOf(p)).isEqualTo(190_000);
        assertThat(batch(v)).containsEntry("status", "ORDERED");

        post(v, box, true);
        assertThat(stockOf(p)).isEqualTo(2);
    }

    @Test
    void aBoxOpenedByMistakeIsGivenUpAndAnEmptyOneIsNotReceived() {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long box = open(v);
        refused(SupplyError.EMPTY_BOX, () -> post(v, box, true));
        refused(SupplyError.REASON_REQUIRED, () -> boxes.giveUp(id(v), box, key(), version(v), " "));
        boxes.giveUp(id(v), box, key(), version(v), "не та поставка");
        assertThat(state(box)).isEqualTo(SupplyBox.State.VOID);
        assertThat(boxes.sheet(id(v), open(v)).no()).isEqualTo(2);
    }

    @Test
    void theGoodsInHandAreCountedRightAfterTheCheck() {
        Product p = shown(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        fixing.reopen(id(v), key(), v.version(), "ещё раз");
        fixing.fix(id(v), key(), version(v), true);
        assertThat(queries.one(id(v)).boxes()).extracting(SupplyBoxHead::state).containsExactly(SupplyBox.State.COUNTING);
    }
}
