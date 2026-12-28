package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.PutAsideRow.Settled;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Calculated;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.ReceiptShelf.Shelved;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyResolution;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Action;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Decision;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Item;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Marks;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What to do with the things of a box that did not fit the order. What goes on the shelf is calculated first, needs a retail price of
 * its own and gets there exactly like the goods of a box; the rest is only written down.
 */
@Service
public class SupplyDiscrepancies {

    private record Asked(SupplyResolution resolution, SupplyPriceChoice price, String token) {
    }

    private final SupplyCommands commands;
    private final SupplyBoxes boxes;
    private final PutAsideRow rows;
    private final ReceiptCalculation calculation;
    private final ReceiptPrices prices;
    private final ReceiptShelf shelf;
    private final ExtraPurchase purchases;
    private final PreorderBatchRepository batches;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyDiscrepancies(SupplyCommands commands, SupplyBoxes boxes, PutAsideRow rows, ReceiptCalculation calculation, ReceiptPrices prices,
                               ReceiptShelf shelf, ExtraPurchase purchases, PreorderBatchRepository batches, SiteRevalidator site, CurrentActor actor,
                               SupplyJson json, Clock clock) {
        this.commands = commands;
        this.boxes = boxes;
        this.rows = rows;
        this.calculation = calculation;
        this.prices = prices;
        this.shelf = shelf;
        this.purchases = purchases;
        this.batches = batches;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
    }

    /** Only a decision that puts something on the shelf has anything to show: the others have no token and need none. */
    @Transactional(readOnly = true)
    public SupplyReceiptPreview preview(long id, SupplyResolution r) {
        SupplyBox b = boxes.posted(id, r.box());
        List<SupplyLine> own = boxes.own(id);
        Settled what = rows.of(r, json.read(b.getDiscrepancies(), Discrepancies.class), own);
        if (what.row() == null) {
            return new SupplyReceiptPreview(null, null, List.of(), 0, 0, 0, 0, List.of());
        }
        PreorderBatch batch = batches.findById(boxes.batchOf(id)).orElseThrow();
        return prices.preview(id, b, calculation.of(what.row(), json.write(r), own, b, batch, false));
    }

    /** @param price what the goods will be sold for; null — nothing goes on the shelf */
    public SupplyMutation resolve(long id, UUID key, Long version, SupplyResolution r, SupplyPriceChoice price, String token) {
        return commands.run(id, new Command(key, version, "DISCREPANCY_RESOLVE", new Asked(r, price, token)), s -> {
            requireAccounting(s);
            SupplyBox b = boxes.posted(id, r.box());
            Discrepancies all = json.read(b.getDiscrepancies(), Discrepancies.class);
            List<SupplyLine> own = boxes.own(id);
            Settled what = rows.of(r, all, own);
            Instant now = clock.instant();
            Decision d = what.row() == null ? decision(all, what, null, now) : received(s, b, all, own, what, new Asked(r, price, token), now);
            b.decided(json.write(all.with(d)));
            return Outcome.of(SupplyChange.note(b.getBoxNo() + "/" + r.item() + " " + r.action())).marked(new Marks(d.lineId(), b.getId(), null, null));
        });
    }

    /** Goods of the box are in the accounting, or there were only things that nobody ordered. */
    static void requireAccounting(Supply s) {
        if (!s.getPhase().expected() && s.getPhase() != Supply.Phase.RECEIVED) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }

    private Decision received(Supply s, SupplyBox b, Discrepancies all, List<SupplyLine> own, Settled what, Asked asked, Instant now) {
        PreorderBatch batch = batches.findForUpdate(s.getBatchId()).orElseThrow();
        SupplyReceiving.requireReceivable(s, batch);
        Calculated c = calculation.of(what.row(), json.write(asked.resolution()), own, b, batch, true);
        Position p = c.positions().getFirst();
        Map<String, AgreedPrice> agreed = Map.of();
        if (p.row().accepted() > 0) {
            if (asked.price() == null) {
                throw new DomainException.Conflict(SupplyError.PRICE_CONFIRMATION_REQUIRED).withDetails(Map.of("goods", p.row().goods()));
            }
            agreed = Map.of(p.row().goods(), prices.decided(p, asked.price(), actor.userId(), now));
        }
        if (!prices.saw(asked.token(), c)) {
            throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", prices.preview(s.getId(), b, c)));
        }
        List<SupplyLine> lines = own;
        if (what.action().bought()) {
            SupplyLine bought = purchases.add(s, b, all.nextDecision(), what, p, own.size(), now);
            lines = new ArrayList<>(own);
            lines.add(bought);
            p = p.of(bought.getId());
        }
        Shelved done = shelf.put(s, b, batch, lines, List.of(p), agreed, kind(what.action()), now);
        site.allChanged();
        return decision(all, what, new Put(p.row().receipts().getFirst().lineId(), done), now);
    }

    private static PreorderBatchItem.Receipt kind(Action a) {
        return switch (a) {
            case REPLACEMENT -> PreorderBatchItem.Receipt.REPLACEMENT;
            case PAID, SAMPLE -> PreorderBatchItem.Receipt.SURPLUS;
            default -> PreorderBatchItem.Receipt.NORMAL;
        };
    }

    private record Put(long lineId, Shelved done) {
    }

    /** @param put null — nothing went on the shelf */
    private Decision decision(Discrepancies all, Settled what, Put put, Instant now) {
        Item i = what.item();
        return put == null
                ? new Decision(all.nextDecision(), i.id(), what.action(), what.qty(), what.damaged(), null, null, null, null, null, what.note(), actor.userId(),
                now, null)
                : new Decision(all.nextDecision(), i.id(), what.action(), what.qty(), what.damaged(), what.row().goods(), put.lineId(), put.done().receipts(),
                put.done().goods().getFirst().before(), put.done().goods().getFirst().after(), what.note(), actor.userId(), now, null);
    }
}
