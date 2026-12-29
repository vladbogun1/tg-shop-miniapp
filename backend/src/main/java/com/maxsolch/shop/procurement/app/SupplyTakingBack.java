package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Action;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Decision;
import com.maxsolch.shop.procurement.domain.receiving.PriceTrail;
import com.maxsolch.shop.procurement.domain.receiving.PriceTrail.Step;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Marks;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * «Отменить»: a received box, or one decision about a thing that was put aside, is taken back whole — while nothing has happened to
 * its units. The record of what was done stays in the history of the box.
 */
@Service
public class SupplyTakingBack {

    private final SupplyCommands commands;
    private final SupplyBoxes boxes;
    private final SupplyBoxRepository store;
    private final PreorderBatchItemRepository items;
    private final ReceiptRemoval removal;
    private final SupplyAccess access;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyTakingBack(SupplyCommands commands, SupplyBoxes boxes, SupplyBoxRepository store, PreorderBatchItemRepository items,
                            ReceiptRemoval removal, SupplyAccess access, SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.boxes = boxes;
        this.store = store;
        this.items = items;
        this.removal = removal;
        this.access = access;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
    }

    /** The whole box, with everything that was decided about it. */
    public SupplyMutation box(long id, long box, UUID key, Long version, String reason) {
        String why = SupplyReason.required(reason);
        return commands.run(id, new Command(key, version, "BOX_REVERSE", List.of(box, why)), s -> {
            SupplyBox b = received(s, box);
            requireMine(s, b.getPostedBy());
            Discrepancies all = json.read(b.getDiscrepancies(), Discrepancies.class);
            List<Decision> live = all.decisions().stream().filter(d -> d.live() && d.action().shelves()).toList();
            boolean asBefore = takeBack(s, items.findBySupplyBoxId(box), live, trail(id).without(x -> x.boxId() == box));
            b.takenBack(clock.instant());
            return told(Outcome.of(SupplyChange.note(String.valueOf(b.getBoxNo()))).because(why).marked(new Marks(null, box, null, null)), asBefore);
        });
    }

    public SupplyMutation decision(long id, long box, int decision, UUID key, Long version, String reason) {
        String why = SupplyReason.required(reason);
        return commands.run(id, new Command(key, version, "DISCREPANCY_UNDO", List.of(box, decision, why)), s -> {
            SupplyBox b = received(s, box);
            Discrepancies all = json.read(b.getDiscrepancies(), Discrepancies.class);
            Decision d = all.decision(decision).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            if (!d.live()) {
                throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
            }
            requireMine(s, d.by());
            if (d.action() == Action.COUNTED && all.live(d.item()).size() > 1) {
                throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
            }
            boolean asBefore = !d.action().shelves()
                    || takeBack(s, receipts(d), List.of(d), trail(id).without(x -> x.boxId() == box && x.decision() == decision));
            b.decided(json.write(all.undone(decision, clock.instant())));
            return told(Outcome.of(SupplyChange.note(b.getBoxNo() + "/" + d.item() + " " + d.action())).because(why)
                    .marked(new Marks(d.lineId(), box, null, null)), asBefore);
        });
    }

    private static Outcome told(Outcome o, boolean asBefore) {
        return asBefore ? o : o.warning("PRICE_STAYS");
    }

    private SupplyBox received(Supply s, long box) {
        SupplyDiscrepancies.requireAccounting(s);
        return boxes.posted(s.getId(), box);
    }

    /** Whoever did it may take it back; so may those who answer for the supply. */
    private void requireMine(Supply s, Long by) {
        if (!Long.valueOf(actor.userId()).equals(by)) {
            access.requireChange(s);
        }
    }

    private boolean takeBack(Supply s, List<PreorderBatchItem> receipts, List<Decision> undone, PriceTrail.Cut prices) {
        if (undone.stream().anyMatch(d -> d.action().bought())) {
            access.requireFinance();                          // a purchase goes away with it
        }
        List<Long> bought = undone.stream().filter(d -> d.action().bought()).map(Decision::lineId).toList();
        if (receipts.isEmpty() && bought.isEmpty()) {
            return true;
        }
        boolean asBefore = removal.remove(s, receipts, bought, prices);
        site.allChanged();
        return asBefore;
    }

    /** Every price the supply left in the shop, oldest first. */
    private PriceTrail trail(long id) {
        List<Step> out = new ArrayList<>();
        for (SupplyBox b : store.findBySupplyIdOrderByBoxNo(id)) {
            if (b.getState() != SupplyBox.State.POSTED) {
                continue;
            }
            Instant at = b.getPostedAt();
            json.read(b.getResult(), BoxResult.class).goods().stream().filter(p -> p.accepted() > 0)
                    .forEach(p -> out.add(new Step(b.getId(), 0, BoxGoods.parse(p.goods()).productId(), at, p.before(), p.after())));
            Discrepancies later = json.read(b.getDiscrepancies(), Discrepancies.class);
            later.prices().forEach(p -> out.add(new Step(b.getId(), 0, BoxGoods.parse(p.goods()).productId(), p.at(), p.before(), p.after())));
            later.decisions().stream().filter(d -> d.live() && d.qty() > d.damaged() && d.after() != null)
                    .forEach(d -> out.add(new Step(b.getId(), d.id(), BoxGoods.parse(d.goods()).productId(), d.at(), d.before(), d.after())));
        }
        return PriceTrail.of(out);
    }

    /** With the units that have turned out to be other goods since. */
    private List<PreorderBatchItem> receipts(Decision d) {
        return Stream.concat(items.findAllById(d.receipts()).stream(), items.findByPartOfIdIn(d.receipts()).stream()).toList();
    }
}
