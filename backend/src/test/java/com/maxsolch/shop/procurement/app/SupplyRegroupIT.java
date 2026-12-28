package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Goods go from one supply to another and supplies become one, without a kopeck lost on the way. */
class SupplyRegroupIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyTransferring transferring;
    @Autowired
    private SupplyMerging merging;
    @Autowired
    private SupplySplitting splitting;
    @Autowired
    private SupplyCancelling cancelling;
    @Autowired
    private BatchExpenseRepository expenses;

    private SupplyView see(SupplyView v) {
        return queries.one(id(v));
    }

    private SupplyView see(String id) {
        return queries.one(Long.parseLong(id));
    }

    private List<SupplyPosition> all(SupplyView v) {
        return see(v).orders().stream().flatMap(o -> o.positions().stream()).toList();
    }

    private List<SupplyPosition> live(SupplyView v) {
        return all(v).stream().filter(p -> p.state() == SupplyLine.State.ACTIVE).toList();
    }

    private SupplyPosition of(SupplyView v, Product p) {
        return live(v).stream().filter(x -> x.card().productId().equals(id(p))).findFirst().orElseThrow();
    }

    private static List<Long> ids(SupplyPosition... p) {
        return java.util.Arrays.stream(p).map(x -> Long.valueOf(x.id())).toList();
    }

    private long cost(SupplyView... all) {
        return java.util.Arrays.stream(all).mapToLong(v -> live(v).stream().mapToLong(p -> p.price().netUahMinor()).sum()).sum();
    }

    private SupplyRegrouped transfer(SupplyView from, SupplyView to, SupplyPosition... goods) {
        return transferring.transfer(id(from), key(), version(from), to == null ? null : id(to), to == null ? null : (Long) version(to), ids(goods));
    }

    private BatchExpense pay(SupplyView v, long minor) {
        BatchExpense e = new BatchExpense();
        e.setBatchId(((Number) batch(v).get("id")).longValue());
        e.setKind("SHIPPING");
        e.setAmountMinor(minor);
        e.setCurrency("UAH");
        e.setFxRate(java.math.BigDecimal.ONE);
        return expenses.save(e);
    }

    private long carried(SupplyView v) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(manual_extra_minor), 0) FROM preorder_batch_items WHERE batch_id = ?", Long.class, batch(v).get("id"));
    }

    private void receive(SupplyView v, Product p, int units, boolean rest) {
        long box = open(v);
        count(v, box, id(p), units, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, rest);
    }

    @Test
    void aPartOfTheGoodsComesWithANewSupplyAndGoesBack() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "496.67"), new Bought(id(pad), 1, "210.05"));
        long before = cost(v);
        SupplyPosition line = of(v, mouse);
        UUID k = key();
        long at = version(v);
        SupplyRegrouped done = transferring.transfer(id(v), k, at, null, null, ids(line));
        assertThat(transferring.transfer(id(v), k, at, null, null, ids(line))).isEqualTo(done);

        SupplyView w = see(done.others().getFirst().id());
        assertThat(w.phase()).isEqualTo(Supply.Phase.FIXED);
        assertThat(live(w)).singleElement().satisfies(p -> {
            assertThat(p.cameFrom()).isEqualTo(v.id());
            assertThat(p.qty()).isEqualTo(3);
        });
        assertThat(all(v)).filteredOn(p -> p.state() == SupplyLine.State.SPLIT).singleElement().satisfies(p -> assertThat(p.wentTo()).isEqualTo(w.id()));
        assertThat(cost(v, w)).isEqualTo(before);
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(v), key(), version(v), "ошибка"));
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(w), key(), version(w), "ошибка"));
        refused(SupplyError.NOTHING_LEFT, () -> transfer(v, null, of(v, pad)));
        refused(SupplyError.VERSION_CONFLICT, () -> transferring.takeBack(id(w), key(), version(w), id(v), at, ids(of(w, mouse))));

        transferring.takeBack(id(w), key(), version(w), id(v), version(v), ids(of(w, mouse)));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.CANCELLED);
        assertThat(live(v)).hasSize(2);
        assertThat(cost(v)).isEqualTo(before);
        refused(SupplyError.NOTHING_LEFT, () -> cancelling.restore(id(w), key(), version(w), null));
        fixing.reopen(id(v), key(), version(v), "ошибка");
        assertThat(see(v).blockers()).isEmpty();
        assertThat(live(v)).hasSize(2);
    }

    @Test
    void theRestOfAPartlyReceivedSupplyComesWithAnother() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "500"), new Bought(id(pad), 2, "200"));
        SupplyView w = expected(new Bought(id(shown(80_000)), 1, "300"));
        pay(v, 14_000);
        receive(v, mouse, 2, true);
        assertThat(carried(v)).isEqualTo(10_000);
        refused(SupplyError.ALREADY_RECEIVED, () -> transfer(v, w, of(v, mouse)));
        refused(SupplyError.ALREADY_RECEIVED, () -> transfer(w, v, of(w, live(w).getFirst())));

        SupplyRegrouped done = transfer(v, w, of(v, pad));
        assertThat(done.supply().warnings()).containsExactly("EXPENSES_STAY");
        assertThat(see(v).phase()).isEqualTo(Supply.Phase.RECEIVED);
        assertThat(carried(v)).isEqualTo(14_000);
        assertThat(live(w)).hasSize(2);

        splitting.split(id(w), key(), version(w), Long.parseLong(of(w, pad).id()), List.of(1, 1));
        refused(SupplyError.HAS_DEPENDENCIES, () -> transferring.takeBack(id(w), key(), version(w), id(v), version(v), ids(of(w, pad))));
        splitting.join(id(w), key(), version(w), Long.parseLong(of(w, pad).id()));
        transferring.takeBack(id(w), key(), version(w), id(v), version(v), ids(of(w, pad)));
        assertThat(see(v).phase()).isEqualTo(Supply.Phase.PARTIAL);
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.FIXED);
        assertThat(carried(v)).isEqualTo(10_000);

        transfer(v, w, of(v, pad));
        receive(w, pad, 2, true);
        assertThat(stockOf(pad)).isEqualTo(2);
        refused(SupplyError.ALREADY_RECEIVED, () -> transferring.takeBack(id(w), key(), version(w), id(v), version(v), ids(of(w, pad))));
    }

    private SupplyPosition of(SupplyView v, SupplyPosition p) {
        return live(v).stream().filter(x -> x.id().equals(p.id())).findFirst().orElseThrow();
    }

    @Test
    void fixedSuppliesBecomeOneWithTheirExpensesAndPartAgain() {
        Product mouse = shown(190_000);
        Product pad = shown(80_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "500"));
        SupplyView w = expected(new Bought(id(pad), 2, "200"));
        long before = cost(v, w);
        pay(v, 6_000);
        long paid = pay(w, 1_000).getId();
        String order = w.orders().getFirst().id();
        merging.merge(id(v), key(), version(v), Map.of(id(w), version(w)));

        assertThat(see(w)).satisfies(x -> {
            assertThat(x.phase()).isEqualTo(Supply.Phase.MERGED);
            assertThat(x.mergedInto()).isEqualTo(v.id());
            assertThat(x.orders()).isEmpty();
        });
        assertThat(see(v).merged()).containsExactly(w.id());
        assertThat(see(v).orders()).anyMatch(o -> o.id().equals(order));
        assertThat(cost(v)).isEqualTo(before);
        assertThat(batch(w)).containsEntry("status", "CANCELLED");
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(v), key(), version(v), "ошибка"));

        merging.undo(id(v), key(), version(v), id(w), version(w));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.FIXED);
        assertThat(cost(w)).isEqualTo(40_000);
        assertThat(cost(v)).isEqualTo(100_000);
        assertThat(batch(w)).containsEntry("status", "ORDERED");
        assertThat(expenses.findById(paid).orElseThrow()).satisfies(e -> {
            assertThat(e.getAllocationData()).isNull();
            assertThat(e.getBatchId()).isEqualTo(((Number) batch(w).get("id")).longValue());
        });
        refused(SupplyError.ALREADY_RESOLVED, () -> merging.undo(id(v), key(), version(v), id(w), version(w)));

        merging.merge(id(v), key(), version(v), Map.of(id(w), version(w)));
        receive(v, mouse, 2, true);
        assertThat(carried(v)).isEqualTo(6_000);
        refused(SupplyError.ALREADY_RECEIVED, () -> merging.undo(id(v), key(), version(v), id(w), version(w)));
        receive(v, pad, 2, true);
        assertThat(carried(v)).isEqualTo(7_000);
        assertThat(see(v).phase()).isEqualTo(Supply.Phase.RECEIVED);
    }

    @Test
    void onlyThoseWhoMayDoIt() {
        SupplyView v = expected(new Bought(id(shown(190_000)), 2, "500"));
        SupplyView w = expected(new Bought(id(shown(190_000)), 2, "500"));
        as(OTHER);
        refused(SupplyError.NOT_OWNER, () -> transfer(v, w, live(v).getFirst()));
        refused(SupplyError.FINANCE_ONLY, () -> merging.merge(id(v), key(), version(v), Map.of(id(w), version(w))));
    }

    @Test
    void twoDraftsTypedByHandAreFixedFirst() {
        SupplyView v = typed();
        SupplyView w = typed();
        refused(SupplyError.MERGE_CONFLICT, () -> merging.merge(id(v), key(), version(v), Map.of(id(w), version(w))));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.REVIEW);
        SupplyView fixed = expected(new Bought(id(shown(190_000)), 2, "500"));
        refused(SupplyError.WRONG_PHASE, () -> merging.merge(id(v), key(), version(v), Map.of(id(fixed), version(fixed))));
        refused(SupplyError.WRONG_PHASE, () -> merging.merge(id(fixed), key(), version(fixed), Map.of(id(v), version(v))));
    }

    private SupplyView typed() {
        return queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, "Товар " + key().toString().replaceAll("[-0-9]", ""), null, "1", null,
                id(shown(190_000)))).id()));
    }
}
