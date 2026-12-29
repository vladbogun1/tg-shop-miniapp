package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyCancelPreview;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.PreorderBatch.EtaMode;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.Supply.Transport;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A fixed order on its way: where it is, what of it will not come, and both ways back. */
class SupplyOrderIT extends AbstractSupplyReceivingIT {

    private static final LocalDate DAY = LocalDate.of(2027, 2, 10);

    @Autowired
    private SupplyDelivery delivery;
    @Autowired
    private SupplyCancelling cancelling;
    @Autowired
    private SupplyCosts costs;

    private List<Long> line(SupplyView v, Product p) {
        return jdbc.queryForList("SELECT id FROM supply_lines WHERE supply_id = ? AND product_id = ?", Long.class, id(v), p.getId());
    }

    private void cancel(SupplyView v, List<Long> lines, SupplyQueueAction queue) {
        cancelling.cancel(id(v), key(), version(v), lines, queue, false, "поставщик не отправил", cancelling.preview(id(v), lines).token());
    }

    private void receive(SupplyView v, Product p, int qty) {
        long box = open(v);
        count(v, box, id(p), qty, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);
    }

    private Supply.Phase phase(SupplyView v) {
        return queries.one(id(v)).phase();
    }

    private List<Long> shares(SupplyView v) {
        return jdbc.queryForList("SELECT manual_extra_minor FROM preorder_batch_items WHERE batch_id = ? ORDER BY id", Long.class, batch(v).get("id"));
    }

    @Test
    void theDeliveryIsSeenByCustomersAndFollowsTheRestAfterTheFirstBox() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "400.00"));
        refused(SupplyError.BAD_ETA, () -> delivery.set(id(v), key(), version(v), Transport.IN_TRANSIT,
                new SupplyShipment(EtaMode.RANGE, DAY, DAY.minusDays(1), null, null, null)));

        as(OTHER);
        SupplyShipment sent = new SupplyShipment(EtaMode.DATE, DAY, null, " Meest ", "AB123", SupplyShipment.Way.AIR);
        delivery.set(id(v), key(), version(v), Transport.IN_TRANSIT, sent);
        assertThat(delivery.set(id(v), key(), version(v), Transport.IN_TRANSIT, sent).changed()).isFalse();
        assertThat(batch(v)).containsEntry("status", "IN_TRANSIT").containsEntry("eta_mode", "DATE").containsEntry("eta_from", java.sql.Date.valueOf(DAY));
        assertThat(batch(v).get("in_transit_at")).isNotNull();
        assertThat(queries.one(id(v)).shipment()).isEqualTo(new SupplyShipment(EtaMode.DATE, DAY, null, "Meest", "AB123", SupplyShipment.Way.AIR));

        as(FINANCE);
        receive(v, mouse, 1);
        delivery.set(id(v), key(), version(v), Transport.CUSTOMS, new SupplyShipment(EtaMode.APPROX, DAY.plusDays(9), null, null, null, null));
        assertThat(batch(v)).containsEntry("status", "ARRIVED").containsEntry("eta_mode", "APPROX").containsEntry("eta_to", java.sql.Date.valueOf(DAY.plusDays(9)));
        assertThat(queries.one(id(v)).transport()).isEqualTo(Transport.CUSTOMS);
    }

    @Test
    void aLineGivenUpBeforeTheFirstBoxLeavesTheOthersToBeReceived() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "400.00"), new Bought(id(pad), 1, "200.00"));
        long user = waiting(pad);

        SupplyCancelPreview seen = cancelling.preview(id(v), line(v, pad));
        assertThat(seen.whole()).isFalse();
        assertThat(seen.people()).isEqualTo(1);
        refused(SupplyError.QUEUE_CHOICE_REQUIRED, () -> cancelling.cancel(id(v), key(), version(v), line(v, pad), null, false, "нет", seen.token()));
        waiting(pad);
        refused(SupplyError.PREVIEW_CHANGED, () -> cancelling.cancel(id(v), key(), version(v), line(v, pad), SupplyQueueAction.CLOSE, false, "нет", seen.token()));
        cancel(v, line(v, pad), SupplyQueueAction.CLOSE);

        assertThat(phase(v)).isEqualTo(Supply.Phase.FIXED);
        assertThat(placeOf(user)).startsWith("CANCELLED");
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(v), key(), version(v), "ошибка"));
        receive(v, mouse, 2);
        assertThat(phase(v)).isEqualTo(Supply.Phase.RECEIVED);
        assertThat(stockOf(mouse)).isEqualTo(2);

        cancelling.restore(id(v), key(), version(v), 1);
        assertThat(phase(v)).isEqualTo(Supply.Phase.PARTIAL);
        refused(SupplyError.ALREADY_RESOLVED, () -> cancelling.restore(id(v), key(), version(v), 1));
        receive(v, pad, 1);
        assertThat(phase(v)).isEqualTo(Supply.Phase.RECEIVED);
    }

    @Test
    void theExpensesOfTheUnitsThatWillNotComeGoToThoseThatDidAndBack() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 4, "400.00"));
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency) VALUES (?, 'FREIGHT', 4000, 'UAH')", batch(v).get("id"));
        receive(v, mouse, 1);
        assertThat(shares(v)).containsExactly(1_000L);

        cancel(v, List.of(), null);
        assertThat(phase(v)).isEqualTo(Supply.Phase.RECEIVED);
        assertThat(shares(v)).containsExactly(4_000L);

        cancelling.restore(id(v), key(), version(v), 1);
        assertThat(shares(v)).containsExactly(1_000L);
        assertThat(phase(v)).isEqualTo(Supply.Phase.PARTIAL);
    }

    @Test
    void whatTheSupplierDidNotGiveBackIsALossOfTheSupplyAndNotOfItsGoods() {
        Product mouse = shown(15_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "100.00"));
        jdbc.update("UPDATE supply_lines SET net_uah_minor = 10000 WHERE supply_id = ?", id(v));
        receive(v, mouse, 1);
        String token = cancelling.preview(id(v), List.of()).token();
        cancelling.cancel(id(v), key(), version(v), List.of(), null, true, "пропала в дороге", token);

        assertThat(costs.view(id(v)).purchaseMinor() + costs.view(id(v)).unreturnedMinor()).isEqualTo(10_000);
        assertThat(costs.view(id(v)).unreturnedMinor()).isEqualTo(6_666);
        assertThat(queries.one(id(v)).closings()).singleElement().matches(SupplyViews.SupplyClosed::lost);

        cancelling.restore(id(v), key(), version(v), 1);
        assertThat(costs.view(id(v)).unreturnedMinor()).isZero();
    }

    @Test
    void aSupplyCancelledWholeHasNoLoss() {
        SupplyView v = expected(new Bought(id(shown(15_000)), 1, "100.00"));
        String token = cancelling.preview(id(v), List.of()).token();
        refused(SupplyError.VALIDATION, () -> cancelling.cancel(id(v), key(), version(v), List.of(), null, true, "нет", token));
    }

    @Test
    void aWholeOrderIsCancelledOnceAndExpectedAgain() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "400.00"));
        long user = waiting(mouse);
        long box = open(v);
        refused(SupplyError.BOX_OPEN, () -> cancelling.preview(id(v), List.of()));
        boxes.giveUp(id(v), box, key(), version(v), "не та");

        UUID k = key();
        long at = version(v);
        String token = cancelling.preview(id(v), List.of()).token();
        SupplyMutation done = cancelling.cancel(id(v), k, at, List.of(), SupplyQueueAction.KEEP, false, "отказались", token);
        assertThat(cancelling.cancel(id(v), k, at, List.of(), SupplyQueueAction.KEEP, false, "отказались", token)).isEqualTo(done);
        assertThat(phase(v)).isEqualTo(Supply.Phase.CANCELLED);
        assertThat(batch(v)).containsEntry("status", "CANCELLED");
        assertThat(placeOf(user)).isEqualTo("WAITING:0");
        refused(SupplyError.WRONG_PHASE, () -> boxes.open(id(v), key(), version(v), null));

        cancelling.restore(id(v), key(), version(v), null);
        assertThat(phase(v)).isEqualTo(Supply.Phase.FIXED);
        assertThat(batch(v)).containsEntry("status", "ORDERED").containsEntry("cancelled_at", null);
        receive(v, mouse, 2);
        assertThat(stockOf(mouse)).isEqualTo(2);
    }

    @Test
    void theNumberOfACancelledOrderMayBeTakenAndThenItDoesNotComeBack() {
        Product mouse = shown(190_000);
        String no = "TB" + System.nanoTime();
        SupplyView first = numbered(mouse, no);
        cancel(first, List.of(), null);
        SupplyView second = numbered(mouse, no);

        refused(SupplyError.DUPLICATE_ORDER, () -> cancelling.restore(id(first), key(), version(first), null));

        cancel(second, List.of(), null);
        cancelling.restore(id(first), key(), version(first), null);
        assertThat(phase(first)).isEqualTo(Supply.Phase.FIXED);
    }

    private SupplyView numbered(Product p, String no) {
        SupplyView v = expected(new Bought(id(p), 1, "400.00"));
        fixing.reopen(id(v), key(), version(v), "номер");
        SupplyView open = queries.one(id(v));
        SupplyView named = set(open, SupplyEdit.ORDER_NO, open.orders().getFirst().id(), no, "");
        assertThat(named.questions()).isEmpty();
        fixing.fix(id(v), key(), version(v));
        return queries.one(id(v));
    }

    @Test
    void whoIsStillBroughtTheGoodsIsNotAskedAbout() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "400.00"));
        expected(new Bought(id(mouse), 1, "400.00"));
        long user = waiting(mouse);

        assertThat(cancelling.preview(id(v), List.of()).choices()).isEmpty();
        cancel(v, List.of(), null);

        assertThat(placeOf(user)).isEqualTo("WAITING:0");
    }

    @Test
    void aColleagueDoesNotCancelTheOrder() {
        SupplyView v = expected(new Bought(id(shown(190_000)), 2, "400.00"));
        as(OTHER);
        refused(SupplyError.NOT_OWNER, () -> cancelling.preview(id(v), List.of()));
    }
}
