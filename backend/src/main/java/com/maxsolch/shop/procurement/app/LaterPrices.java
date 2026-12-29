package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.CorrectionStep.Work;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.LaterPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Goods get on the shelf by a correction: what they will be sold for is agreed to like in a box, and the box remembers it, so that its
 * way back brings the old price.
 */
@Component
class LaterPrices {

    private final SupplyBoxRepository boxes;
    private final ReceiptCalculation calculation;
    private final ReceiptPrices prices;
    private final ProcurementCards cards;
    private final CurrentActor actor;
    private final SupplyJson json;

    LaterPrices(SupplyBoxRepository boxes, ReceiptCalculation calculation, ReceiptPrices prices, ProcurementCards cards, CurrentActor actor, SupplyJson json) {
        this.boxes = boxes;
        this.calculation = calculation;
        this.prices = prices;
        this.cards = cards;
        this.actor = actor;
        this.json = json;
    }

    SupplyBox box(long id) {
        return boxes.findById(id).orElseThrow();
    }

    /** @param waiting how many are still expected after it */
    Position position(Work w, SupplyBox box, String goods, List<Receipt> receipts, int waiting) {
        Row row = new Row(goods, State.READY, receipts.stream().mapToInt(Receipt::qty).sum(), receipts, 0, 0, waiting);
        return calculation.of(row, "correction", w.own(), box, w.batch(), true).positions().getFirst();
    }

    SupplyReceiptPrice asked(Work w, Position p) {
        return prices.asked(w.supply().getId(), p);
    }

    /** @return null — nothing is decided yet: it is only a preview */
    AgreedPrice decided(Work w, Position p) {
        SupplyPriceChoice choice = w.asked().price();
        return choice == null ? null : prices.decided(p, choice, actor.userId(), w.now());
    }

    /** The card gets the price that was agreed to: units that are on the shelf already turn out to be these goods. */
    void agree(Work w, SupplyBox box, Position p) {
        AgreedPrice agreed = decided(w, p);
        if (agreed != null) {
            cards.price(p.product(), agreed.chosenMinor());
            remember(w, box, p.row().goods(), agreed.before(), new Tag(p.product().getPriceMinor(), p.product().getCompareAtMinor(), p.product().getPriceVersion()));
        }
    }

    /** Units that came in a box of another supply: that supply is not locked, and its box cannot be taken back any more. */
    void remember(Work w, SupplyBox box, String goods, Tag before, Tag after) {
        if (box.getSupplyId() == w.supply().getId()) {
            box.decided(json.write(json.read(box.getDiscrepancies(), Discrepancies.class).with(new LaterPrice(goods, before, after, w.now()))));
        }
    }
}
