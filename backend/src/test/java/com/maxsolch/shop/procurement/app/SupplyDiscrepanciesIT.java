package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyDecision;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPutAside;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyResolution;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.Supply.Phase;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Action;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** What did not fit the order is decided about by a person, and everything that was received can be taken back while it is untouched. */
class SupplyDiscrepanciesIT extends AbstractSupplyReceivingIT {

    @Autowired
    SupplyDiscrepancies discrepancies;
    @Autowired
    SupplyTakingBack takingBack;
    @Autowired
    SupplyCorrections corrections;
    @Autowired
    Checkout checkout;

    // ---------------------------------------------------------------- steps

    private SupplyPutAside aside(SupplyView v, long box, String goods) {
        return boxes.result(id(v), box).putAside().stream().filter(a -> a.goods().equals(goods)).findFirst().orElseThrow();
    }

    private SupplyMutation resolve(SupplyView v, SupplyResolution r, Way way, Long price) {
        SupplyReceiptPreview seen = discrepancies.preview(id(v), r);
        if (seen.token() == null) {
            return discrepancies.resolve(id(v), key(), version(v), r, null, null);
        }
        var row = seen.rows().getFirst();
        return discrepancies.resolve(id(v), key(), version(v), r,
                row.price() == null ? null : new SupplyPriceChoice(row.goods(), way, price, row.price().seen()), seen.token());
    }

    private SupplyMutation keep(SupplyView v, SupplyResolution r) {
        return resolve(v, r, Way.KEEP, null);
    }

    private static SupplyResolution plain(long box, int item, Action a, int qty, Integer damaged) {
        return new SupplyResolution(box, item, a, qty, damaged, null, null, null, null, null);
    }

    private static SupplyResolution instead(long box, int item, int qty, long line, Long extra, String note) {
        return new SupplyResolution(box, item, Action.REPLACEMENT, qty, null, null, line, null, extra, note);
    }

    private static SupplyResolution paid(long box, int item, int qty, Long unit, String note) {
        return new SupplyResolution(box, item, Action.PAID, qty, null, null, null, unit, null, note);
    }

    private long line(SupplyView v, String goods) {
        return jdbc.queryForObject("SELECT id FROM supply_lines WHERE supply_id = ? AND product_id = UUID_TO_BIN(?) AND line_state = 'ACTIVE' "
                + "AND source_key NOT LIKE 'extra-%'", Long.class, id(v), goods);
    }

    private Map<String, Object> counters(long line) {
        return jdbc.queryForMap("SELECT qty_received, qty_replaced FROM supply_lines WHERE id = ?", line);
    }

    /** Purchase × units still on the shelf or sold: what the receipts of the supply cost. */
    private long costOf(SupplyView v) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(i.unit_price_fx * i.qty_arrived), 0) FROM preorder_batch_items i JOIN supplies s ON s.batch_id = i.batch_id "
                + "WHERE s.id = ?", Long.class, id(v));
    }

    private int receipts(SupplyView v) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM preorder_batch_items i JOIN supplies s ON s.batch_id = i.batch_id WHERE s.id = ?", Integer.class, id(v));
    }

    private Phase phase(SupplyView v) {
        return queries.one(id(v)).phase();
    }

    private long received(SupplyView v, Product p, int qty, Way way, Long price) {
        long box = open(v);
        count(v, box, id(p), qty, null, 0);
        agree(v, box, id(p), way, price);
        post(v, box, true);
        return box;
    }

    private void buy(Product p, int qty) {
        checkout.createOrder(checkout(8_410_000L + (long) (Math.random() * 9_000), "+380501112233", p, qty));
    }

    // ---------------------------------------------------------------- decisions

    @Test
    void anotherGoodsKeptInsteadCloseTheOrderedUnitAtItsPurchase() {
        Product black = shown(119_000);
        Product white = shown(119_000, 2);
        SupplyView v = expected(new Bought(id(black), 2, "496.62"));
        long box = open(v);
        count(v, box, id(black), 1, null, 0);
        count(v, box, id(white), 1, 1, 0);
        agree(v, box, id(black), Way.KEEP, null);
        post(v, box, true);
        assertThat(List.of(phase(v), stockOf(white))).containsExactly(Phase.PARTIAL, 2);
        assertThat(queries.one(id(v)).boxes().getFirst().putAside()).isEqualTo(1);

        SupplyResolution r = instead(box, 1, 1, line(v, id(black)), null, null);
        SupplyReceiptPreview seen = discrepancies.preview(id(v), r);
        assertThat(seen.rows().getFirst().price().suggestedMinor()).as("by the purchase of the replaced unit").isEqualTo(99_000);
        refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, () -> discrepancies.resolve(id(v), key(), version(v), r, null, seen.token()));
        SupplyPriceChoice price = new SupplyPriceChoice(id(white), Way.KEEP, null, seen.rows().getFirst().price().seen());
        SupplyResolution other = instead(box, 1, 1, line(v, id(black)), 5_000L, "доплата по чеку");
        refused(SupplyError.PRICE_BASIS_CHANGED, () -> discrepancies.resolve(id(v), key(), version(v), other, price, seen.token()));
        UUID k = key();
        long at = version(v);
        SupplyMutation done = discrepancies.resolve(id(v), k, at, r, price, seen.token());
        assertThat(discrepancies.resolve(id(v), k, at, r, price, seen.token())).as("a repeat is the same decision").isEqualTo(done);

        assertThat(List.of(stockOf(white), lotsLeftOf(white), stockOf(black))).containsExactly(3, 3, 1);
        assertThat(counters(line(v, id(black)))).containsEntry("qty_received", 1).containsEntry("qty_replaced", 1);
        assertThat(jdbc.queryForMap("SELECT receipt_kind, unit_price_fx, unit_from FROM preorder_batch_items WHERE product_id = ?", (Object) white.getId()))
                .containsEntry("receipt_kind", "REPLACEMENT").containsEntry("unit_from", 2);
        assertThat(costOf(v)).isEqualTo(99_324);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
        assertThat(queries.one(id(v)).boxes().getFirst().putAside()).isZero();
        refused(SupplyError.ALREADY_RESOLVED, () -> discrepancies.preview(id(v), r));

        takingBack.decision(id(v), box, 1, key(), version(v), "передумали");
        assertThat(List.of(stockOf(white), lotsLeftOf(white), stockOf(black), receipts(v))).containsExactly(2, 2, 1, 1);
        assertThat(counters(line(v, id(black)))).containsEntry("qty_received", 1).containsEntry("qty_replaced", 0);
        assertThat(phase(v)).isEqualTo(Phase.PARTIAL);
        refused(SupplyError.ALREADY_RESOLVED, () -> takingBack.decision(id(v), box, 1, key(), version(v), "ещё раз"));

        resolve(v, other, Way.MANUAL, 125_000L);
        assertThat(costOf(v)).as("with what was paid on top").isEqualTo(104_324);
        assertThat(priceOf(white)).isEqualTo(125_000);
        assertThat(aside(v, box, id(white)).decisions()).extracting(SupplyDecision::id, SupplyDecision::undone).containsExactly(tuple(1, true), tuple(2, false));
    }

    @Test
    void aDecisionIsTakenBackWithTheUnitsThatTurnedOutToBeOtherGoods() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        Product other = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 1, "500.00"));
        long box = open(v);
        count(v, box, id(mouse), 1, null, 0);
        count(v, box, id(pad), 3, 3, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        keep(v, paid(box, 1, 3, 30_000L, "чек"));
        long extra = jdbc.queryForObject("SELECT id FROM supply_lines WHERE supply_id = ? AND source_key LIKE 'extra-%'", Long.class, id(v));
        SupplyCorrection c = new SupplyCorrection(SupplyCorrectionKind.GOODS, String.valueOf(extra), null, null, null, null, 1, null, Known.key(UUID.fromString(id(other)), null), null, "другой коврик", null);
        SupplyCorrectionPreview seen = corrections.preview(id(v), c);
        corrections.apply(id(v), key(), version(v), priced(c, seen, Way.KEEP, null), seen.token());
        assertThat(List.of(stockOf(pad), stockOf(other), receipts(v))).containsExactly(2, 1, 3);

        takingBack.decision(id(v), box, 1, key(), version(v), "не платили");
        assertThat(List.of(stockOf(pad), lotsLeftOf(pad), stockOf(other), lotsLeftOf(other), receipts(v))).containsExactly(0, 0, 0, 0, 1);
        assertThat(costOf(v)).isEqualTo(50_000);
    }

    @Test
    void extraMoneyIsSplitToTheKopeck() {
        Product black = shown(20_000);
        Product white = shown(20_000);
        SupplyView v = expected(new Bought(id(black), 3, "100.00"));
        long box = open(v);
        count(v, box, id(black), 0, null, 0);
        count(v, box, id(white), 3, 3, 0);
        post(v, box, true);
        assertThat(phase(v)).as("nothing is on the shelf yet").isEqualTo(Phase.FIXED);

        keep(v, instead(box, 1, 3, line(v, id(black)), 100L, "чек"));
        assertThat(costOf(v)).isEqualTo(30_100);
        assertThat(List.of(stockOf(white), lotsLeftOf(white))).containsExactly(3, 3);
        assertThat(batch(v)).containsEntry("status", "ARRIVED");
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
    }

    @Test
    void whatWasBoughtBesidesTheOrderOrGivenForFreeSaysWhereItsMoneyIsFrom() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 1, "500.00"));
        long box = open(v);
        count(v, box, id(mouse), 1, null, 0);
        count(v, box, id(pad), 4, 4, 1);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);

        refused(SupplyError.SOURCE_MISSING, () -> discrepancies.preview(id(v), paid(box, 1, 2, null, "чек")));
        refused(SupplyError.REASON_REQUIRED, () -> discrepancies.preview(id(v), paid(box, 1, 2, 30_000L, " ")));
        refused(SupplyError.SOURCE_MISSING, () -> discrepancies.preview(id(v), new SupplyResolution(box, 1, Action.REPLACEMENT, 1, null, null, null, null, null, null)));
        refused(SupplyError.NO_EXPECTED_LINES, () -> discrepancies.preview(id(v), instead(box, 1, 1, line(v, id(mouse)), null, null)));
        refused(SupplyError.BAD_QUANTITY, () -> discrepancies.preview(id(v), paid(box, 1, 4, 30_000L, "чек")));
        as(OTHER);
        refused(SupplyError.FINANCE_ONLY, () -> discrepancies.preview(id(v), paid(box, 1, 2, 30_000L, "чек")));
        as(FINANCE);

        resolve(v, paid(box, 1, 2, 30_000L, "чек"), Way.SUGGESTED, null);
        assertThat(priceOf(pad)).as("by its own purchase").isEqualTo(60_000);
        keep(v, new SupplyResolution(box, 1, Action.SAMPLE, 1, null, null, null, null, null, "подарок поставщика"));
        assertThat(aside(v, box, id(pad))).extracting(SupplyPutAside::left, SupplyPutAside::leftDamaged).containsExactly(0, 1);
        keep(v, plain(box, 1, Action.RETURN, 1, 1));

        assertThat(List.of(stockOf(pad), lotsLeftOf(pad))).containsExactly(3, 3);
        assertThat(costOf(v)).isEqualTo(110_000);
        assertThat(jdbc.queryForList("SELECT CONCAT(qty_ordered, ':', qty_received, ':', net_uah_minor) FROM supply_lines WHERE supply_id = ? AND source_key LIKE 'extra-%' ORDER BY id",
                String.class, id(v))).containsExactly("2:2:60000", "1:1:0");
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);

        takingBack.decision(id(v), box, 1, key(), version(v), "не платили");
        assertThat(List.of(stockOf(pad), lotsLeftOf(pad))).containsExactly(1, 1);
        assertThat(costOf(v)).isEqualTo(50_000);
        assertThat(phase(v)).as("nothing of a cancelled purchase is expected").isEqualTo(Phase.RECEIVED);
    }

    @Test
    void aDisputedNumberIsSettledBeforeAnythingElse() {
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(pad), 2, "100.00"));
        long box = open(v);
        count(v, box, id(pad), 4, 3, 0);
        post(v, box, true);
        assertThat(stockOf(pad)).isZero();

        refused(SupplyError.COUNT_INCOMPLETE, () -> discrepancies.preview(id(v), plain(box, 1, Action.ORDERED, 2, 0)));
        keep(v, plain(box, 1, Action.COUNTED, 3, 1));
        refused(SupplyError.ALREADY_RESOLVED, () -> keep(v, plain(box, 1, Action.COUNTED, 3, 0)));
        refused(SupplyError.NO_EXPECTED_LINES, () -> discrepancies.preview(id(v), plain(box, 1, Action.ORDERED, 3, 1)));
        keep(v, plain(box, 1, Action.ORDERED, 2, 1));

        assertThat(List.of(stockOf(pad), lotsLeftOf(pad))).containsExactly(1, 1);
        assertThat(costOf(v)).isEqualTo(20_000);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
        assertThat(aside(v, box, id(pad)).left()).isEqualTo(1);
        refused(SupplyError.HAS_DEPENDENCIES, () -> takingBack.decision(id(v), box, 1, key(), version(v), "пересчёт"));
        keep(v, plain(box, 1, Action.ELSEWHERE, 1, 0));
        assertThat(queries.one(id(v)).boxes().getFirst().putAside()).isZero();
        assertThat(stockOf(pad)).isEqualTo(1);
    }

    @Test
    void aThingTheBoxDidNotKnowNeedsACard() {
        Product mouse = shown(190_000);
        Product found = shown(70_000);
        SupplyView v = expected(new Bought(id(mouse), 1, "500.00"));
        long box = open(v);
        String unknown = "?" + key();
        count(v, box, id(mouse), 0, null, 0);
        count(v, box, unknown, 1, null, 0);
        post(v, box, true);

        refused(SupplyError.PRODUCT_GONE, () -> discrepancies.preview(id(v), instead(box, 1, 1, line(v, id(mouse)), null, null)));
        keep(v, new SupplyResolution(box, 1, Action.REPLACEMENT, 1, null, id(found), line(v, id(mouse)), null, null, null));
        assertThat(stockOf(found)).isEqualTo(1);
        assertThat(queries.one(id(v)).sums().received()).isEqualTo(1);
        assertThat(aside(v, box, unknown).decisions()).extracting(SupplyDecision::goods, SupplyDecision::title).containsExactly(tuple(id(found), found.getTitle()));
    }

    // ---------------------------------------------------------------- the way back

    @Test
    void aBoxIsTakenBackWithItsDecisionsAndPrices() {
        Product black = shown(119_000, 1);
        Product white = shown(100_000);
        jdbc.update("UPDATE products SET compare_at_minor = 130000 WHERE id = ?", (Object) black.getId());
        SupplyView v = expected(new Bought(id(black), 3, "500.00"));
        long box = open(v);
        count(v, box, id(black), 2, null, 1);
        count(v, box, id(white), 1, 1, 0);
        agree(v, box, id(black), Way.MANUAL, 140_000L);
        post(v, box, true);
        resolve(v, instead(box, 1, 1, line(v, id(black)), null, null), Way.MANUAL, 111_000L);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
        refused(SupplyError.REASON_REQUIRED, () -> takingBack.box(id(v), box, key(), version(v), " "));

        UUID k = key();
        long at = version(v);
        SupplyMutation done = takingBack.box(id(v), box, k, at, "не та коробка");
        assertThat(takingBack.box(id(v), box, k, at, "не та коробка")).isEqualTo(done);
        assertThat(done.warnings()).isEmpty();

        assertThat(List.of(stockOf(black), lotsLeftOf(black), stockOf(white), lotsLeftOf(white), receipts(v))).containsExactly(1, 1, 0, 0, 0);
        assertThat(List.of(priceOf(black), priceOf(white))).containsExactly(119_000L, 100_000L);
        assertThat(jdbc.queryForObject("SELECT compare_at_minor FROM products WHERE id = ?", Long.class, (Object) black.getId())).isEqualTo(130_000);
        assertThat(counters(line(v, id(black)))).containsEntry("qty_received", 0).containsEntry("qty_replaced", 0);
        assertThat(state(box)).isEqualTo(SupplyBox.State.REVERSED);
        assertThat(phase(v)).isEqualTo(Phase.PARTIAL);
        refused(SupplyError.BOX_CLOSED, () -> takingBack.box(id(v), box, key(), version(v), "ещё раз"));

        received(v, black, 3, Way.KEEP, null);
        assertThat(List.of(stockOf(black), lotsLeftOf(black))).as("the same goods come again").containsExactly(4, 4);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
    }

    @Test
    void aPriceSomebodyDecidedAboutSinceStays() {
        Product p = shown(119_000);
        SupplyView v = expected(new Bought(id(p), 2, "500.00"));
        long first = received(v, p, 1, Way.MANUAL, 140_000L);
        long second = received(v, p, 1, Way.KEEP, null);
        assertThat(takingBack.box(id(v), first, key(), version(v), "не та").warnings()).as("the second box agreed to it").containsExactly("PRICE_STAYS");
        assertThat(priceOf(p)).isEqualTo(140_000);

        tx.executeWithoutResult(s -> products.findById(p.getId()).orElseThrow().reprice(150_000));
        takingBack.box(id(v), second, key(), version(v), "не та");
        assertThat(priceOf(p)).isEqualTo(150_000);
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(0, 0);
    }

    @Test
    void everyPriceReturnsStepByStep() {
        Product p = shown(100_000);
        SupplyView v = expected(new Bought(id(p), 3, "500.00"));
        long first = received(v, p, 1, Way.MANUAL, 120_000L);
        long second = open(v);
        count(v, second, id(p), 1, null, 0);
        count(v, second, "?a", 1, null, 0);
        agree(v, second, id(p), Way.MANUAL, 130_000L);
        post(v, second, true);
        resolve(v, new SupplyResolution(second, 1, Action.ORDERED, 1, null, id(p), null, null, null, null), Way.MANUAL, 140_000L);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);

        assertThat(takingBack.decision(id(v), second, 1, key(), version(v), "не то").warnings()).isEmpty();
        assertThat(priceOf(p)).isEqualTo(130_000);
        assertThat(takingBack.box(id(v), second, key(), version(v), "не та").warnings()).isEmpty();
        assertThat(priceOf(p)).isEqualTo(120_000);
        assertThat(takingBack.box(id(v), first, key(), version(v), "не та").warnings()).isEmpty();
        assertThat(priceOf(p)).isEqualTo(100_000);
    }

    @Test
    void aPriceAnotherSupplyAgreedToStays() {
        Product p = shown(119_000);
        SupplyView a = expected(new Bought(id(p), 1, "500.00"));
        SupplyView b = expected(new Bought(id(p), 1, "500.00"));
        long box = received(a, p, 1, Way.MANUAL, 140_000L);
        received(b, p, 1, Way.KEEP, null);

        assertThat(takingBack.box(id(a), box, key(), version(a), "не та").warnings()).containsExactly("PRICE_STAYS");
        assertThat(priceOf(p)).isEqualTo(140_000);
    }

    @Test
    void aBoxBeingCountedOutlivesTheLastExpectedUnit() {
        Product p = shown(119_000);
        SupplyView v = expected(new Bought(id(p), 2, "500.00"));
        long first = open(v);
        count(v, first, id(p), 1, null, 0);
        count(v, first, "?a", 1, null, 0);
        agree(v, first, id(p), Way.KEEP, null);
        post(v, first, true);
        long second = open(v);
        keep(v, new SupplyResolution(first, 1, Action.ORDERED, 1, null, id(p), null, null, null, null));
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);

        count(v, second, id(p), 1, 1, 0);
        post(v, second, true);

        assertThat(state(second)).isEqualTo(SupplyBox.State.POSTED);
        assertThat(boxes.result(id(v), second).putAside()).hasSize(1);
        assertThat(stockOf(p)).isEqualTo(2);
    }

    @Test
    void aPurchaseIsTakenBackOnlyByThoseWhoSeeTheMoney() {
        Product p = shown(119_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        as(OTHER);
        long box = open(v);
        count(v, box, id(p), 2, 2, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);
        as(FINANCE);
        keep(v, paid(box, 1, 1, 60_000L, "доплатили 600 ₴"));
        as(OTHER);

        refused(SupplyError.FINANCE_ONLY, () -> takingBack.box(id(v), box, key(), version(v), "не та"));
        assertThat(boxes.result(id(v), box).putAside().getFirst().decisions().getFirst().note()).isNull();
        assertThat(stockOf(p)).isEqualTo(2);
    }

    @Test
    void soldUnitsAreNotTakenBack() {
        Product p = shown(119_000);
        SupplyView v = expected(new Bought(id(p), 2, "500.00"));
        long box = received(v, p, 2, Way.MANUAL, 140_000L);
        buy(p, 1);
        refused(SupplyError.UNITS_USED, () -> takingBack.box(id(v), box, key(), version(v), "не та"));
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(1, 1);
        assertThat(priceOf(p)).isEqualTo(140_000);
        assertThat(state(box)).isEqualTo(SupplyBox.State.POSTED);
    }

    @Test
    void unitsKeptForTheQueueAreNotTakenBack() {
        Product p = shown(119_000);
        long user = waiting(p);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long box = received(v, p, 1, Way.KEEP, null);
        assertThat(placeOf(user)).isEqualTo("HELD:1");
        jdbc.update("UPDATE preorder_subscriptions SET notified_at = notified_at - INTERVAL 1 HOUR WHERE user_id = ?", user);
        refused(SupplyError.HOLD_CONFLICT, () -> takingBack.box(id(v), box, key(), version(v), "не та"));
        assertThat(List.of(stockOf(p), lotsLeftOf(p))).containsExactly(1, 1);
    }

    // ---------------------------------------------------------------- the whole way

    /** 16 units, nine lines, 11 684,52: two boxes, wrong goods in the first one kept instead of the ordered ones. */
    @Test
    void sixteenUnitsComeInTwoBoxesWithAReplacement() {
        Product a = shown(249_000);
        Product b = shown(269_000);
        Product mats = withVariants("Soft", "Xsoft", "Large");
        String soft = id(mats) + "/" + variant(mats, "Soft");
        String xsoft = id(mats) + "/" + variant(mats, "Xsoft");
        String large = id(mats) + "/" + variant(mats, "Large");
        Product dots = shown(49_000, 4);
        Product black = shown(119_000);
        Product white = shown(119_000, 2);
        Product board = shown(369_000, 2);
        Product ice = shown(110_000);
        long user = waiting(a);
        SupplyView v = expected(new Bought(id(a), 2, "1110.42"), new Bought(id(b), 1, "1222.02"), new Bought(soft, 2, "719.82"), new Bought(xsoft, 2, "775.62"),
                new Bought(large, 1, "831.42"), new Bought(id(dots), 3, "217.62"), new Bought(id(black), 2, "496.62"), new Bought(id(board), 1, "1668.42"),
                new Bought(id(ice), 2, "552.42"));

        long first = open(v);
        Map<String, Integer> one = Map.of(id(a), 2, id(b), 1, soft, 2, xsoft, 1, large, 0, id(dots), 3, id(black), 1, id(board), 0, id(ice), 0);
        one.forEach((goods, n) -> count(v, first, goods, n, null, 0));
        count(v, first, id(white), 1, 1, 0);
        one.forEach((goods, n) -> {
            if (n > 0) {
                agree(v, first, goods, Way.KEEP, null);
            }
        });
        post(v, first, true);
        assertThat(costOf(v)).isEqualTo(680_760);
        assertThat(placeOf(user)).isEqualTo("HELD:1");
        assertThat(stockOf(a)).isEqualTo(2);

        keep(v, instead(first, 1, 1, line(v, id(black)), null, null));
        assertThat(costOf(v)).isEqualTo(730_422);
        assertThat(stockOf(white)).isEqualTo(3);
        assertThat(phase(v)).isEqualTo(Phase.PARTIAL);

        long second = open(v);
        assertThat(boxes.sheet(id(v), second).rows()).extracting("goods").containsExactlyInAnyOrder(xsoft, large, id(board), id(ice));
        Map<String, Integer> two = Map.of(xsoft, 1, large, 1, id(board), 1, id(ice), 2);
        two.forEach((goods, n) -> count(v, second, goods, n, null, 0));
        two.keySet().forEach(goods -> agree(v, second, goods, Way.KEEP, null));
        post(v, second, true);

        assertThat(costOf(v)).isEqualTo(1_168_452);
        assertThat(phase(v)).isEqualTo(Phase.RECEIVED);
        assertThat(jdbc.queryForObject("SELECT SUM(i.qty_arrived) FROM preorder_batch_items i JOIN supplies s ON s.batch_id = i.batch_id WHERE s.id = ?", Integer.class, id(v)))
                .isEqualTo(16);
        for (Product p : List.of(a, b, mats, dots, black, white, board, ice)) {
            assertThat(lotsLeftOf(p)).as(p.getTitle()).isEqualTo(stockOf(p));
        }
        assertThat(List.of(stockOf(mats), stockOf(dots), stockOf(black), stockOf(board), stockOf(ice))).containsExactly(5, 7, 1, 3, 2);
    }
}
