package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.CorrectionStep.Work;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyClosing;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult.Posted;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.LaterPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * More units of a line have come than were written down. They came with those that came last and cost the same: first the ones still
 * expected, then the ones that were given up, and only what is above the order is a purchase.
 */
@Component
class LateUnits {

    private final SupplyBoxRepository boxes;
    private final ReceiptCalculation calculation;
    private final ReceiptPrices prices;
    private final ReceiptShelf shelf;
    private final SupplyAccess access;
    private final CurrentActor actor;
    private final SupplyJson json;

    LateUnits(SupplyBoxRepository boxes, ReceiptCalculation calculation, ReceiptPrices prices, ReceiptShelf shelf, SupplyAccess access, CurrentActor actor, SupplyJson json) {
        this.boxes = boxes;
        this.calculation = calculation;
        this.prices = prices;
        this.shelf = shelf;
        this.access = access;
        this.actor = actor;
        this.json = json;
    }

    /** @param price what they will be sold for has to be agreed to, like in a box; null — nothing got on the shelf */
    record Added(List<String> warnings, SupplyReceiptPrice price) {
    }

    Added add(Work w, SupplyLine l, List<PreorderBatchItem> came, int units) {
        List<String> warnings = expect(w, l, units);
        SupplyBox box = boxes.findById(came.stream().max(Comparator.comparing(PreorderBatchItem::getId)).orElseThrow().getSupplyBoxId()).orElseThrow();
        Expected e = calculation.expected(w.own()).stream().filter(x -> x.lineId() == l.getId()).findFirst().orElseThrow();
        Row row = new Row(BoxGoods.key(l), State.READY, units, ReceiptPlan.more(e, units), 0, 0, l.waiting() - units);
        Position p = calculation.of(row, "correction", w.own(), box, w.batch(), true).positions().getFirst();
        SupplyReceiptPrice ask = prices.asked(w.supply().getId(), p);
        SupplyPriceChoice choice = w.asked().price();
        Map<String, AgreedPrice> agreed = choice == null ? Map.of() : Map.of(row.goods(), prices.decided(p, choice, actor.userId(), w.now()));
        Posted done = shelf.put(w.supply(), box, w.batch(), w.own(), List.of(p), agreed, PreorderBatchItem.Receipt.NORMAL, w.now()).goods().getFirst();
        if (choice != null) {
            box.decided(json.write(json.read(box.getDiscrepancies(), Discrepancies.class).with(new LaterPrice(row.goods(), done.before(), done.after(), w.now()))));
        }
        if (done.heldPeople() > 0) {
            warnings.add("QUEUE_GETS");
        }
        return new Added(warnings, ask);
    }

    /** The line waits for {@code units} at least. */
    private List<String> expect(Work w, SupplyLine l, int units) {
        List<String> warnings = new ArrayList<>();
        int back = Math.min(Math.max(0, units - l.waiting()), l.getQtyClosed());
        if (back > 0) {
            l.unclosed(back, w.now());
            SupplyDetails d = json.read(w.supply().getDetails(), SupplyDetails.class);
            w.supply().remembers(json.write(d.closings(SupplyClosing.without(d.closings(), l.getId(), back, w.now()))));
            warnings.add("CLOSED_CAME");
        }
        int bought = units - l.waiting();
        if (bought > 0) {
            access.requireFinance();
            l.bought(bought, w.now());
            warnings.add("LINE_GROWS");
        }
        return warnings;
    }
}
