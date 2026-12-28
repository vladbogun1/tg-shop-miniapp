package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.site.app.SiteRevalidator;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Calculated;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.BatchQueue.HandOut;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult.Posted;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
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
    private final PreorderBatchItemRepository items;
    private final SupplyDocumentRepository documents;
    private final Products products;
    private final ProcurementCards cards;
    private final Stock stock;
    private final BatchQueue queue;
    private final SupplyMemory memory;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyReceiving(SupplyBoxes boxes, ReceiptCalculation calculation, ReceiptPrices prices, PreorderBatchRepository batches,
                           PreorderBatchItemRepository items, SupplyDocumentRepository documents, Products products, ProcurementCards cards, Stock stock,
                           BatchQueue queue, SupplyMemory memory, SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock) {
        this.boxes = boxes;
        this.calculation = calculation;
        this.prices = prices;
        this.batches = batches;
        this.items = items;
        this.documents = documents;
        this.products = products;
        this.cards = cards;
        this.stock = stock;
        this.queue = queue;
        this.memory = memory;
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
        if (batch.getStatus().open() != (s.getPhase() == Supply.Phase.FIXED) || batch.getStatus() == PreorderBatch.Status.CANCELLED) {
            throw new DomainException.Conflict(SupplyError.RECEIVED_BEFORE);
        }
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
        boolean came = c.positions().stream().anyMatch(p -> !p.row().receipts().isEmpty());
        if (!came && aside.items().isEmpty()) {
            throw new DomainException.Conflict(SupplyError.EMPTY_BOX);
        }
        Instant now = clock.instant();
        BoxResult result = came ? receive(s, b, batch, own, c, checks, now) : new BoxResult(1, null);
        b.posted(actor.userId(), now, json.write(result), json.write(aside));
        if (came) {
            site.allChanged();
        }
        return Outcome.of(SupplyChange.note(String.valueOf(b.getBoxNo())));
    }

    private static void requireCounted(Calculated c) {
        if (!c.plan().complete()) {
            throw new DomainException.Conflict(SupplyError.COUNT_INCOMPLETE).withDetails(Map.of("goods", c.plan().rows().stream()
                    .filter(r -> r.counted() == null).map(r -> r.goods()).toList()));
        }
    }

    private BoxResult receive(Supply s, SupplyBox b, PreorderBatch batch, List<SupplyLine> own, Calculated c, Map<String, AgreedPrice> checks, Instant now) {
        List<Position> coming = c.positions().stream().filter(p -> !p.row().receipts().isEmpty()).toList();
        checks.forEach((goods, k) -> cards.price(c.byGoods().get(goods).product(), k.chosenMinor()));
        Map<Long, SupplyLine> lines = own.stream().collect(Collectors.toMap(SupplyLine::getId, Function.identity()));
        Map<Long, byte[]> orders = new HashMap<>();
        documents.findBySupplyIdOrderById(s.getId()).forEach(d -> orders.put(d.getId(), d.getOrderKey()));
        for (Position p : coming) {
            for (Receipt r : p.row().receipts()) {
                shelve(p, r, lines.get(r.lineId()), b, batch.getId());
            }
            p.row().receipts().stream().collect(Collectors.groupingBy(Receipt::lineId, Collectors.summingInt(Receipt::qty))).forEach((line, qty) -> {
                SupplyLine l = lines.get(line);
                l.received(qty, now);
                memory.observed(l, orders.get(l.getDocumentId()), b.getId(), false);
            });
        }
        products.saveAll(coming.stream().map(Position::product).distinct().toList());
        List<Posted> done = new ArrayList<>();
        for (Position p : coming) {
            HandOut h = p.row().accepted() == 0 || !ReceiptCalculation.onSale(p.product()) ? new HandOut(0, 0, 0, 0, 0)
                    : queue.handOut(p.product(), p.variant(), batch.getId(), batch.distributionEnum(), batch.getHoldHours(), false);
            Product card = p.product();
            done.add(new Posted(p.row().goods(), p.row().accepted(), p.row().damaged(), p.row().waiting(), p.stock(), Lines.stockOf(card, p.variant()), p.tag(),
                    new Tag(card.getPriceMinor(), card.getCompareAtMinor(), card.getPriceVersion()),
                    checks.containsKey(p.row().goods()) ? checks.get(p.row().goods()).way() : null, h.heldPeople(), h.heldQty(), h.notifiedPeople()));
        }
        if (batch.getStatus().open()) {
            batch.moveTo(PreorderBatch.Status.ARRIVED);
            batch.setArrivedAt(b.getReceivedAt());
        }
        s.received(own.stream().anyMatch(l -> l.waiting() > 0));
        return new BoxResult(1, done);
    }

    private void shelve(Position p, Receipt r, SupplyLine line, SupplyBox b, long batchId) {
        PreorderBatchItem i = new PreorderBatchItem();
        i.setBatchId(batchId);
        i.setProductId(line.getProductId());
        i.setVariantId(line.getVariantId());
        i.setQtyOrdered(r.qty());
        i.setQtyArrived(r.qty());
        i.setUnitPriceFx(r.unitMinor());
        i.setWeightG(line.getWeightG());
        i.setManualExtraMinor(0L);
        i.setSupplyLineId(line.getId());
        i.setSupplyBoxId(b.getId());
        i.setUnitFrom(r.unitFrom());
        i.setReceiptKind(r.damaged() ? PreorderBatchItem.Receipt.DAMAGED : PreorderBatchItem.Receipt.NORMAL);
        i.setPhysicalAt(b.getReceivedAt());
        long id = items.save(i).getId();
        if (r.damaged()) {
            stock.arriveBroken(p.product(), p.variant(), r.qty(), id);
        } else {
            stock.arrive(p.product(), p.variant(), r.qty(), id);
        }
    }
}
