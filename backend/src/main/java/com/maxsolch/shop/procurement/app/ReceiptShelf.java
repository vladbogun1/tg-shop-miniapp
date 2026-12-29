package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.ProductShelf;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.BatchQueue.HandOut;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult.Posted;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Goods of a supply go on the shelf: the agreed prices, the receipts with their lots, the queue, the counters of the lines and the
 * state of the supply — one way for a whole box and for a thing that was put aside. The products are locked by the calculation.
 */
@Component
class ReceiptShelf {

    /** @param receipts ids of the batch lines that were made */
    record Shelved(List<Posted> goods, List<Long> receipts) {
    }

    private final PreorderBatchItemRepository items;
    private final SupplyDocumentRepository documents;
    private final Products products;
    private final ProcurementCards cards;
    private final ProductShelf shelf;
    private final Stock stock;
    private final BatchQueue queue;
    private final SupplyMemory memory;
    private final ReceiptExpenses expenses;

    ReceiptShelf(PreorderBatchItemRepository items, SupplyDocumentRepository documents, Products products, ProcurementCards cards, ProductShelf shelf, Stock stock,
                 BatchQueue queue, SupplyMemory memory, ReceiptExpenses expenses) {
        this.items = items;
        this.documents = documents;
        this.products = products;
        this.cards = cards;
        this.shelf = shelf;
        this.stock = stock;
        this.queue = queue;
        this.memory = memory;
        this.expenses = expenses;
    }

    /**
     * @param coming only positions that have receipts
     * @param checks the agreed price of everything that will be sold, by goods
     * @param kind   of the whole units; broken ones are always DAMAGED
     */
    Shelved put(Supply s, SupplyBox b, PreorderBatch batch, List<SupplyLine> own, List<Position> coming, Map<String, AgreedPrice> checks,
                PreorderBatchItem.Receipt kind, Instant now) {
        Map<Product, Long> agreed = new IdentityHashMap<>();                    // the variants of a card share its price
        coming.stream().filter(p -> checks.containsKey(p.row().goods())).forEach(p -> agreed.put(p.product(), checks.get(p.row().goods()).chosenMinor()));
        agreed.forEach(cards::price);
        if (batch.getStatus().open()) {
            expenses.leaveThePlan(batch);
        }
        Map<Long, SupplyLine> lines = own.stream().collect(Collectors.toMap(SupplyLine::getId, Function.identity()));
        List<Long> receipts = new ArrayList<>();
        for (Position p : coming) {
            p.row().receipts().forEach(r -> receipts.add(receipt(p, r, lines.get(r.lineId()), b, batch.getId(), kind)));
        }
        count(s, b, lines, coming, kind, now);
        products.saveAll(coming.stream().map(Position::product).distinct().toList());
        List<Posted> given = coming.stream().map(p -> handOut(p, batch, checks.get(p.row().goods()))).toList();
        List<Posted> done = shown(coming, given);
        if (batch.getStatus().open()) {
            batch.moveTo(PreorderBatch.Status.ARRIVED);
            batch.setArrivedAt(b.getReceivedAt());
        }
        expenses.spread(batch.getId(), own);
        s.received(own.stream().anyMatch(l -> l.waiting() > 0));
        return new Shelved(done, receipts);
    }

    /** «Показать, когда приедет»: only after the queue has had its share, so that customers see what is really free. */
    private List<Posted> shown(List<Position> coming, List<Posted> given) {
        Map<Product, Boolean> now = new IdentityHashMap<>();
        coming.stream().map(Position::product).forEach(p -> now.computeIfAbsent(p, shelf::arrived));
        return IntStream.range(0, given.size()).mapToObj(i -> now.get(coming.get(i).product()) ? given.get(i).inShop() : given.get(i)).toList();
    }

    private void count(Supply s, SupplyBox b, Map<Long, SupplyLine> lines, List<Position> coming, PreorderBatchItem.Receipt kind, Instant now) {
        Map<Long, byte[]> orders = new HashMap<>();
        documents.findBySupplyIdOrderById(s.getId()).forEach((SupplyDocument d) -> orders.put(d.getId(), d.getOrderKey()));
        coming.stream().flatMap(p -> p.row().receipts().stream()).collect(Collectors.groupingBy(Receipt::lineId, Collectors.summingInt(Receipt::qty)))
                .forEach((line, qty) -> {
                    SupplyLine l = lines.get(line);
                    if (kind == PreorderBatchItem.Receipt.REPLACEMENT) {
                        l.replaced(qty, now);
                    } else {
                        l.received(qty, now);
                    }
                    if (kind == PreorderBatchItem.Receipt.NORMAL) {
                        memory.observed(l, orders.get(l.getDocumentId()), b.getId(), false);
                    }
                });
    }

    private Posted handOut(Position p, PreorderBatch batch, AgreedPrice agreed) {
        Product card = p.product();
        HandOut h = p.row().accepted() == 0 || !ReceiptCalculation.onSale(card) ? new HandOut(0, 0, 0, 0, 0)
                : queue.handOut(card, p.variant(), batch.getId(), batch.distributionEnum(), batch.getHoldHours(), false);
        return new Posted(p.row().goods(), p.row().accepted(), p.row().damaged(), p.row().waiting(), p.stock(), Lines.stockOf(card, p.variant()), p.tag(),
                new Tag(card.getPriceMinor(), card.getCompareAtMinor(), card.getPriceVersion()), agreed == null ? null : agreed.way(), h.heldPeople(),
                h.heldQty(), h.notifiedPeople(), null);
    }

    /** The goods are those that came: of a replacement they are not the goods of the line. */
    private long receipt(Position p, Receipt r, SupplyLine line, SupplyBox b, long batchId, PreorderBatchItem.Receipt kind) {
        PreorderBatchItem i = new PreorderBatchItem();
        i.setBatchId(batchId);
        i.setProductId(p.product().getId());
        i.setVariantId(p.variant() == null ? null : p.variant().getId());
        i.setQtyOrdered(r.qty());
        i.setQtyArrived(r.qty());
        i.setUnitPriceFx(r.unitMinor());
        i.setWeightG(line.getWeightG());
        i.setManualExtraMinor(0L);
        i.setSupplyLineId(line.getId());
        i.setSupplyBoxId(b.getId());
        i.setUnitFrom(r.unitFrom());
        i.setReceiptKind(r.damaged() ? PreorderBatchItem.Receipt.DAMAGED : kind);
        i.setPhysicalAt(b.getReceivedAt());
        long id = items.save(i).getId();
        if (r.damaged()) {
            stock.arriveBroken(p.product(), p.variant(), r.qty(), id);
        } else {
            stock.arrive(p.product(), p.variant(), r.qty(), id);
        }
        return id;
    }
}
