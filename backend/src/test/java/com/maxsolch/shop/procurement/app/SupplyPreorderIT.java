package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.preorder.app.PreorderDtos.SubscriberDto;
import com.maxsolch.shop.preorder.app.SupplyQueue;
import com.maxsolch.shop.preorder.domain.PreorderError;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderPreview;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderRefusal;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderRow;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderTerms;
import com.maxsolch.shop.procurement.app.SupplyTasks.SupplyToDo;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.PreorderBatch.Distribution;
import com.maxsolch.shop.procurement.domain.PreorderBatch.EtaMode;
import com.maxsolch.shop.procurement.domain.Supply.Transport;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import com.maxsolch.shop.procurement.domain.SupplyTask.Kind;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Orders before the goods come, the people waiting for them, and what «Внимание» says about a supply. */
class SupplyPreorderIT extends AbstractSupplyReceivingIT {

    private static final SupplyPreorderTerms ON = new SupplyPreorderTerms(true, Distribution.QUEUE_HOLD, 48);

    @Autowired
    com.maxsolch.shop.preorder.app.AdminPreorders everybody;
    @Autowired
    private SupplyPreorder preorder;
    @Autowired
    private SupplyDelivery delivery;
    @Autowired
    private SupplyQueue queue;
    @Autowired
    private SupplyTasks tasks;
    @Autowired
    private BatchCatalog catalog;

    private void term(SupplyView v, LocalDate day) {
        delivery.set(id(v), key(), version(v), Transport.IN_TRANSIT, new SupplyShipment(EtaMode.DATE, day, null, null, null, null));
    }

    private void choose(SupplyView v, SupplyPreorderTerms terms) {
        preorder.set(id(v), key(), version(v), terms, preorder.preview(id(v), terms).token());
    }

    private boolean offered(Product p) {
        return !catalog.publicLines(p.getId()).isEmpty();
    }

    private long place(long user) {
        return jdbc.queryForObject("SELECT id FROM preorder_subscriptions WHERE user_id = ?", Long.class, user);
    }

    private SupplyToDo task(SupplyView v, Instant at) {
        return tasks.open(at).stream().filter(t -> t.id() == id(v)).findFirst().orElse(null);
    }

    @Test
    void itOpensOnlyWithATermAndACardCustomersSee() {
        Product hidden = product(190_000);
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) hidden.getId());
        SupplyView v = expected(new Bought(id(hidden), 2, "400.00"));

        SupplyPreorderPreview no = preorder.preview(id(v), ON);
        assertThat(no.token()).isNull();
        assertThat(no.refused()).containsExactlyInAnyOrder(SupplyPreorderRefusal.NO_TERM, SupplyPreorderRefusal.NOTHING_SHOWN);
        refused(SupplyError.PREORDER_NOT_ALLOWED, () -> preorder.set(id(v), key(), version(v), ON, null));
        refused(SupplyError.VALIDATION, () -> preorder.preview(id(v), new SupplyPreorderTerms(true, Distribution.QUEUE_HOLD, 169)));
        assertThat(queries.one(id(v)).preorder().enabled()).isFalse();
    }

    @Test
    void openedGoodsAreOfferedAndClosingSendsNobodyAway() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "400.00"));
        long user = waiting(mouse);
        term(v, LocalDate.now().plusDays(20));
        assertThat(offered(mouse)).isFalse();
        SupplyPreorderPreview seen = preorder.preview(id(v), ON);
        assertThat(seen.people()).isEqualTo(1);
        assertThat(seen.rows()).extracting(SupplyPreorderRow::units, SupplyPreorderRow::shown).containsExactly(org.assertj.core.groups.Tuple.tuple(2, true));

        as(OTHER);
        UUID once = key();
        long version = version(v);
        SupplyMutation done = preorder.set(id(v), once, version, ON, seen.token());
        assertThat(preorder.set(id(v), once, version, ON, seen.token())).isEqualTo(done);
        assertThat(offered(mouse)).isTrue();
        assertThat(batch(v)).containsEntry("preorder_open", true).containsEntry("hold_hours", 48);
        assertThat(queries.one(id(v)).preorder()).isEqualTo(ON);

        choose(v, new SupplyPreorderTerms(false, Distribution.QUEUE_HOLD, 48));
        assertThat(offered(mouse)).isFalse();
        assertThat(placeOf(user)).isEqualTo("WAITING:0");
    }

    @Test
    void aCardHiddenMeanwhileIsShownAgainBeforeOpening() {
        Product mouse = shown(190_000);
        Product pad = shown(90_000);
        SupplyView v = expected(new Bought(id(mouse), 1, "400.00"), new Bought(id(pad), 1, "200.00"));
        term(v, LocalDate.now().plusDays(20));
        String token = preorder.preview(id(v), ON).token();
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) pad.getId());

        refused(SupplyError.PREVIEW_CHANGED, () -> preorder.set(id(v), key(), version(v), ON, token));
    }

    @Test
    void theHoldOfAPersonTakenOffGoesToTheNextOne() {
        Product mouse = shown(190_000);
        long first = waiting(mouse);
        long second = waiting(mouse);
        SupplyView v = expected(new Bought(id(mouse), 1, "400.00"));
        long box = open(v);
        count(v, box, id(mouse), 1, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        assertThat(queue.waiting(id(v), null)).extracting(SubscriberDto::userId).containsExactly(first, second);
        assertThat(queue.waiting(id(v), 1L)).isEmpty();
        assertThat(everybody.exportSubscribers(null, null)).as("файл «Что заказать»: все очереди сразу").extracting(SubscriberDto::userId).contains(first, second);
        assertThat(everybody.exportSubscribers(id(mouse), null)).extracting(SubscriberDto::userId).containsExactly(first, second);
        assertThat(Arrays.asList(placeOf(first), placeOf(second))).containsExactly("HELD:1", "WAITING:0");

        refused(SupplyError.REASON_REQUIRED, () -> queue.remove(id(v), place(first), key(), version(v), " "));
        queue.remove(id(v), place(first), key(), version(v), "передумал");
        assertThat(Arrays.asList(placeOf(first), placeOf(second))).containsExactly("CANCELLED:0", "HELD:1");
        refused(PreorderError.QUEUE_ENTRY_NOT_FOUND, () -> queue.remove(id(v), place(first), key(), version(v), "ещё раз"));

        Product other = shown(50_000);
        long stranger = waiting(other);
        refused(PreorderError.QUEUE_ENTRY_NOT_FOUND, () -> queue.remove(id(v), place(stranger), key(), version(v), "не отсюда"));
    }

    @Test
    void whatWaitsForPeopleIsShownToWhoeverCanDoIt() {
        Product mouse = shown(190_000);
        Instant now = Instant.now();
        SupplyView draft = queries.one(Long.parseLong(supplies.byHand(key(), new SupplyEdits.NewLine(null, "Мышь", null, "2", null, id(mouse))).id()));
        assertThat(task(draft, now).task().kind()).isEqualTo(Kind.CHECK);
        as(OTHER);
        assertThat(task(draft, now)).isNull();

        as(FINANCE);
        SupplyView v = expected(new Bought(id(mouse), 1, "400.00"));
        assertThat(task(v, now)).isNull();
        term(v, LocalDate.now().minusDays(3));
        as(OTHER);
        assertThat(task(v, now).task().kind()).isEqualTo(Kind.LATE);

        as(FINANCE);
        long box = open(v);
        assertThat(task(v, now.plus(Duration.ofHours(4))).task().kind()).isEqualTo(Kind.UNFINISHED_COUNT);
        count(v, box, id(mouse), 2, 2, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        assertThat(task(v, now).task().kind()).isEqualTo(Kind.PUT_ASIDE);
        assertThat(task(v, now).task().count()).isEqualTo(1);
    }
}
