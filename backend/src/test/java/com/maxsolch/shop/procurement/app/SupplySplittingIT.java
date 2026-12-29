package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** One line of the paper is several goods of the shop, or goes several ways. */
class SupplySplittingIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplySplitting splitting;

    private List<SupplyPosition> all(SupplyView v) {
        return queries.one(id(v)).orders().stream().flatMap(o -> o.positions().stream()).toList();
    }

    private List<SupplyPosition> live(SupplyView v) {
        return all(v).stream().filter(p -> p.state() == SupplyLine.State.ACTIVE).toList();
    }

    private SupplyMutation split(SupplyView v, SupplyPosition p, Integer... parts) {
        return splitting.split(id(v), key(), version(v), Long.parseLong(p.id()), List.of(parts));
    }

    /** Three units of one hundred, nothing said about the total yet. */
    private SupplyView draft(Product p) {
        String title = "Товар " + key().toString().replaceAll("[-0-9]", "");
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, title, null, "3", null, id(p))).id()));
        String order = v.orders().getFirst().id();
        v = set(v, SupplyEdit.CURRENCY, order, "UAH", v.orders().getFirst().fields().get(SupplyEdit.CURRENCY));
        v = set(v, SupplyEdit.UNIT, live(v).getFirst().id(), "33.35", "");
        v = set(v, SupplyEdit.TOTAL, order, "100.03", "");
        return set(v, SupplyEdit.FREIGHT, "supply", "FREE", "");
    }

    @Test
    void theLineOfACheckedOrderBecomesTwoGoodsThatCostWhatItDid() {
        Product black = shown(8_000);
        Product white = shown(8_000);
        SupplyView v = draft(black);
        assertThat(live(v)).singleElement().satisfies(p -> assertThat(p.price().netUahMinor()).isEqualTo(10_003));
        refused(SupplyError.TOTAL_CHANGED, () -> split(v, live(v).getFirst(), 1, 1));
        refused(SupplyError.TOTAL_CHANGED, () -> split(v, live(v).getFirst(), 3));

        split(v, live(v).getFirst(), 1, 2);
        assertThat(live(v)).extracting(p -> p.price().netUahMinor()).containsExactly(3_335L, 6_668L);
        assertThat(live(v)).extracting(p -> p.card().productId()).containsOnly(id(black));
        SupplyPosition second = live(v).getLast();
        SupplyView w = set(queries.one(id(v)), SupplyEdit.PRODUCT, second.id(), id(white), id(black));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_lines WHERE supply_id = ? AND memory_key IS NOT NULL", Integer.class, id(v))).isZero();
        refused(SupplyError.LINE_SPLIT, () -> set(w, SupplyEdit.QTY, second.id(), "5", "2"));
        refused(SupplyError.LINE_SPLIT, () -> split(v, second, 1, 1));
        assertThat(w.blockers()).isEmpty();

        fixing.fix(id(v), key(), version(v));
        long box = open(v);
        for (Product p : List.of(black, white)) {
            count(v, box, id(p), p == black ? 1 : 2, null, 0);
            agree(v, box, id(p), Way.KEEP, null);
        }
        post(v, box, true);
        assertThat(stockOf(black)).isEqualTo(1);
        assertThat(stockOf(white)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(unit_price_fx * qty_arrived) FROM preorder_batch_items WHERE batch_id = ?", Long.class, batch(v).get("id")))
                .isEqualTo(10_003);
    }

    @Test
    void thePartsOfADraftAreJoinedBackAndTheEventOfTheDivisionIsTakenBackToo() {
        SupplyView v = draft(shown(8_000));
        String whole = live(v).getFirst().key();
        split(v, live(v).getFirst(), 1, 1, 1);
        assertThat(live(v)).hasSize(3);
        splitting.join(id(v), key(), version(v), Long.parseLong(live(v).getLast().id()));
        assertThat(live(v)).singleElement().satisfies(p -> {
            assertThat(p.key()).isEqualTo(whole);
            assertThat(p.qty()).isEqualTo(3);
            assertThat(p.price().netUahMinor()).isEqualTo(10_003);
        });
        refused(SupplyError.ALREADY_RESOLVED, () -> splitting.join(id(v), key(), version(v), Long.parseLong(live(v).getFirst().id())));

        split(v, live(v).getFirst(), 2, 1);
        long event = jdbc.queryForObject("SELECT MAX(id) FROM supply_events WHERE supply_id = ?", Long.class, id(v));
        edits.undo(id(v), key(), version(v), event);
        assertThat(live(v)).hasSize(1);
        assertThat(queries.one(id(v)).blockers()).isEmpty();
    }

    @Test
    void aFixedLineIsDividedWithoutTouchingWhatThePaperSays() {
        Product mouse = shown(8_000);
        SupplyView v = expected(new Bought(id(mouse), 3, "33.35"));
        SupplyPosition line = live(v).getFirst();
        UUID k = key();
        long at = version(v);
        SupplyMutation done = splitting.split(id(v), k, at, Long.parseLong(line.id()), List.of(2, 1));
        assertThat(splitting.split(id(v), k, at, Long.parseLong(line.id()), List.of(2, 1))).isEqualTo(done);

        assertThat(live(v)).extracting(SupplyPosition::qty).containsExactly(2, 1);
        assertThat(live(v)).extracting(p -> p.price().netUahMinor()).containsExactly(6_670L, 3_335L);
        assertThat(all(v)).filteredOn(p -> p.state() == SupplyLine.State.SPLIT).singleElement().satisfies(p -> assertThat(p.qty()).isEqualTo(3));
        assertThat(queries.one(id(v)).sums().units()).isEqualTo(3);
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(v), key(), version(v), "ошибка"));

        splitting.join(id(v), key(), version(v), Long.parseLong(live(v).getFirst().id()));
        split(v, live(v).getFirst(), 1, 2);
        assertThat(live(v)).extracting(SupplyPosition::qty).containsExactly(1, 2);
        // a part of the first division is no longer known by its parent: its number is not given again
        jdbc.update("UPDATE supply_lines SET parent_id = NULL WHERE supply_id = ? AND line_state = 'CANCELLED' LIMIT 1", id(v));
        splitting.join(id(v), key(), version(v), Long.parseLong(live(v).getFirst().id()));
        split(v, live(v).getFirst(), 1, 2);
        long box = open(v);
        refused(SupplyError.BOX_OPEN, () -> split(v, live(v).getLast(), 1, 1));
        count(v, box, id(mouse), 1, 1, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, false);
        refused(SupplyError.ALREADY_RECEIVED, () -> splitting.join(id(v), key(), version(v), Long.parseLong(live(v).getFirst().id())));
        assertThat(stockOf(mouse)).isEqualTo(1);
        assertThat(queries.one(id(v)).sums().received()).isEqualTo(1);
    }
}
