package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.CorrectionStep.Work;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyClosing;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult.Posted;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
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

    private final ReceiptCalculation calculation;
    private final LaterPrices prices;
    private final ReceiptShelf shelf;
    private final SupplyAccess access;
    private final SupplyJson json;

    LateUnits(ReceiptCalculation calculation, LaterPrices prices, ReceiptShelf shelf, SupplyAccess access, SupplyJson json) {
        this.calculation = calculation;
        this.prices = prices;
        this.shelf = shelf;
        this.access = access;
        this.json = json;
    }

    /** @param price what they will be sold for has to be agreed to, like in a box; null — nothing got on the shelf */
    record Added(List<String> warnings, SupplyReceiptPrice price) {
    }

    Added add(Work w, SupplyLine l, List<PreorderBatchItem> came, int units) {
        List<String> warnings = expect(w, l, units);
        SupplyBox box = prices.box(came.stream().max(Comparator.comparing(PreorderBatchItem::getId)).orElseThrow().getSupplyBoxId());
        Expected e = calculation.expected(w.own()).stream().filter(x -> x.lineId() == l.getId()).findFirst().orElseThrow();
        Position p = prices.position(w, box, BoxGoods.key(l), ReceiptPlan.more(e, units), l.waiting() - units);
        SupplyReceiptPrice ask = prices.asked(w, p);
        AgreedPrice agreed = prices.decided(w, p);
        Posted done = shelf.put(w.supply(), box, w.batch(), w.own(), List.of(p), agreed == null ? Map.of() : Map.of(p.row().goods(), agreed),
                PreorderBatchItem.Receipt.NORMAL, w.now()).goods().getFirst();
        if (agreed != null) {
            prices.remember(w, box, p.row().goods(), done.before(), done.after());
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
