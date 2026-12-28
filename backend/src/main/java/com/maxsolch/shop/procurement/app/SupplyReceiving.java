package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.site.app.SiteRevalidator;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Calculated;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * «Зачислить»: the counted box goes on the shelf. Under the locks everything is calculated again and must be what the person saw, with
 * a price agreed to for every goods; then the prices, the receipts with their lots, the queue and the supply are written together or
 * not at all.
 */
@Service
public class SupplyReceiving {

    private final SupplyBoxes boxes;
    private final ReceiptCalculation calculation;
    private final ReceiptPrices prices;
    private final PreorderBatchRepository batches;
    private final ReceiptShelf shelf;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyReceiving(SupplyBoxes boxes, ReceiptCalculation calculation, ReceiptPrices prices, PreorderBatchRepository batches, ReceiptShelf shelf,
                           SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock) {
        this.boxes = boxes;
        this.calculation = calculation;
        this.prices = prices;
        this.batches = batches;
        this.shelf = shelf;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SupplyReceiptPreview compare(long id, long box, boolean finished) {
        SupplyBox b = boxes.counting(id, box);
        PreorderBatch batch = batches.findById(boxes.batchOf(id)).orElseThrow();
        Calculated c = calculation.of(boxes.own(id), b, batch, finished, false);
        requireCounted(c);
        return prices.preview(id, b, c);
    }

    /** One goods at a time: there is no command for all of them. */
    public SupplyMutation confirmPrice(long id, long box, UUID key, Long version, SupplyPriceChoice choice) {
        return boxes.change(id, box, new Command(key, version, "CONFIRM_RETAIL_PRICE", List.of(box, choice)), (s, b) -> {
            PreorderBatch batch = batches.findById(s.getBatchId()).orElseThrow();
            Calculated c = calculation.of(boxes.own(id), b, batch, true, false);
            Position p = c.byGoods().get(choice.goods());
            if (p == null || p.row().accepted() == 0) {
                throw new DomainException.Conflict(SupplyError.PRICE_BASIS_CHANGED).withDetails(Map.of("goods", String.valueOf(choice.goods())));
            }
            b.priced(json.write(prices.of(b).with(choice.goods(), prices.decided(p, choice, actor.userId(), clock.instant()))));
            return Outcome.of(SupplyChange.note(choice.goods()));
        });
    }

    public SupplyMutation post(long id, long box, UUID key, Long version, String token, boolean finished) {
        return boxes.change(id, box, new Command(key, version, "BOX_POST", List.of(box, String.valueOf(token), finished)), (s, b) ->
                post(s, b, token, finished));
    }

    private Outcome post(Supply s, SupplyBox b, String token, boolean finished) {
        PreorderBatch batch = batches.findForUpdate(s.getBatchId()).orElseThrow();
        requireReceivable(s, batch);
        List<SupplyLine> own = boxes.own(s.getId());
        Calculated c = calculation.of(own, b, batch, finished, true);
        requireCounted(c);
        if (c.plan().rows().stream().anyMatch(r -> r.state() == State.RECOUNT)) {
            throw new DomainException.Conflict(SupplyError.COUNT_INCOMPLETE);
        }
        Map<String, AgreedPrice> checks = prices.agreed(b, c);
        if (!prices.saw(token, c)) {
            throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", prices.preview(s.getId(), b, c)));
        }
        Discrepancies aside = Discrepancies.of(c.plan(), json.read(b.getCounts(), BoxCounts.class), own.stream().map(BoxGoods::key).collect(Collectors.toSet()));
        List<Position> coming = c.positions().stream().filter(p -> !p.row().receipts().isEmpty()).toList();
        if (coming.isEmpty() && aside.items().isEmpty()) {
            throw new DomainException.Conflict(SupplyError.EMPTY_BOX);
        }
        Instant now = clock.instant();
        BoxResult result = new BoxResult(1, coming.isEmpty() ? null
                : shelf.put(s, b, batch, own, coming, checks, PreorderBatchItem.Receipt.NORMAL, now).goods());
        b.posted(actor.userId(), now, json.write(result), json.write(aside));
        if (!coming.isEmpty()) {
            site.allChanged();
        }
        return Outcome.of(SupplyChange.note(String.valueOf(b.getBoxNo())));
    }

    /** The version before may have received the batch, or cancelled it, on its own screen. */
    static void requireReceivable(Supply s, PreorderBatch batch) {
        if (batch.getStatus().open() != (s.getPhase() == Supply.Phase.FIXED) || batch.getStatus() == PreorderBatch.Status.CANCELLED) {
            throw new DomainException.Conflict(SupplyError.RECEIVED_BEFORE);
        }
    }

    private static void requireCounted(Calculated c) {
        if (!c.plan().complete()) {
            throw new DomainException.Conflict(SupplyError.COUNT_INCOMPLETE).withDetails(Map.of("goods", c.plan().rows().stream()
                    .filter(r -> r.counted() == null).map(r -> r.goods()).toList()));
        }
    }
}
