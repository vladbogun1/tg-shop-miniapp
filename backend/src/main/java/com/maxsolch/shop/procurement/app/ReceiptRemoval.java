package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.ProductShelf;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.ReceivedUnits;
import com.maxsolch.shop.inventory.app.ReceivedUnits.Received;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.PriceTrail;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/** The way back of {@link ReceiptShelf}: the units, their lots, the receipts, the counters of the lines and the prices — all or nothing. */
@Component
class ReceiptRemoval {

    private final PreorderBatchRepository batches;
    private final PreorderBatchItemRepository items;
    private final SupplyLineRepository lines;
    private final Products products;
    private final ReceivedUnits shelf;
    private final ProcurementCards cards;
    private final ProductShelf display;
    private final CurrentActor actor;
    private final ExtraPurchase purchases;
    private final ReceiptExpenses expenses;
    private final PurchasePrices costs;
    private final SupplyAccess access;
    private final BatchQueue queue;
    private final Clock clock;

    ReceiptRemoval(PreorderBatchRepository batches, PreorderBatchItemRepository items, SupplyLineRepository lines, Products products, ReceivedUnits shelf,
                   ProcurementCards cards, ProductShelf display, CurrentActor actor, ExtraPurchase purchases, ReceiptExpenses expenses, PurchasePrices costs,
                   SupplyAccess access, BatchQueue queue, Clock clock) {
        this.batches = batches;
        this.items = items;
        this.lines = lines;
        this.products = products;
        this.shelf = shelf;
        this.cards = cards;
        this.display = display;
        this.actor = actor;
        this.purchases = purchases;
        this.expenses = expenses;
        this.costs = costs;
        this.access = access;
        this.queue = queue;
        this.clock = clock;
    }

    /**
     * Within the transaction of the command, the supply is locked.
     *
     * @param bought lines that exist only because of these receipts
     * @return whether every price is as it was; false — somebody has decided about one since, and it stays
     */
    boolean remove(Supply s, List<PreorderBatchItem> receipts, Collection<Long> bought, PriceTrail.Cut prices) {
        if (receipts.stream().anyMatch(i -> !s.getBatchId().equals(i.getBatchId()))) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);        // the goods were given to the supply they were bought with
        }
        batches.findForUpdate(s.getBatchId()).orElseThrow();
        Map<String, List<PreorderBatchItem>> byCard = receipts.stream()
                .collect(Collectors.groupingBy(i -> UuidUtil.toString(i.getProductId()), TreeMap::new, Collectors.toList()));
        // every card is locked before anything is touched, in the order all receivings use
        Map<String, Product> locked = new TreeMap<>();
        for (String id : cards(byCard.keySet(), prices)) {
            Optional<Product> p = products.findByIdForUpdate(UuidUtil.toBytes(UUID.fromString(id)));
            if (p.isPresent()) {
                locked.put(id, p.get());
            } else if (byCard.containsKey(id)) {
                throw gone(id);
            }
        }
        Set<Long> together = receipts.stream().map(PreorderBatchItem::getId).collect(Collectors.toSet());
        boolean asBefore = true;
        for (Map.Entry<String, Product> e : locked.entrySet()) {
            Product p = e.getValue();
            takeOff(p, byCard.getOrDefault(e.getKey(), List.of()), together);
            asBefore &= priceBack(p, prices);
            products.save(p);
        }
        items.deleteAll(receipts);
        items.flush();
        expectAgain(s, receipts, bought);
        return asBefore;
    }

    /** Also those whose units have turned out to be other goods since: their price was decided with these receipts too. */
    private static SortedSet<String> cards(Set<String> received, PriceTrail.Cut prices) {
        SortedSet<String> all = new TreeSet<>(received);
        prices.gone().forEach(x -> all.add(x.productId().toString()));
        return all;
    }

    private void takeOff(Product p, List<PreorderBatchItem> receipts, Set<Long> together) {
        Map<String, List<PreorderBatchItem>> byGoods = receipts.stream()
                .collect(Collectors.groupingBy(i -> Known.key(UuidUtil.toUuid(i.getProductId()), i.getVariantId() == null ? null : UuidUtil.toUuid(i.getVariantId())),
                        TreeMap::new, Collectors.toList()));
        byGoods.forEach((goods, own) -> {
            Choice c = BoxGoods.parse(goods);
            ProductVariant v = c.variantId() == null ? null : p.variant(UuidUtil.toBytes(c.variantId()));
            if (c.variantId() == null ? p.hasVariants() : v == null) {
                throw gone(goods);
            }
            queue.takeBackUntold(p, v, own.getFirst().getBatchId());
            ReceivedUnits.Refusal no = shelf.takeBack(p, v, own.stream()
                    .map(i -> new Received(i.getId(), i.getQtyArrived(), i.getReceiptKind() == PreorderBatchItem.Receipt.DAMAGED)).toList(), together);
            if (no != null) {
                throw new DomainException.Conflict(no == ReceivedUnits.Refusal.HELD ? SupplyError.HOLD_CONFLICT : SupplyError.UNITS_USED)
                        .withDetails(Map.of("goods", goods));
            }
        });
    }

    private boolean priceBack(Product p, PriceTrail.Cut prices) {
        UUID id = UuidUtil.toUuid(p.getId());
        Tag back = prices.back(id, new Tag(p.getPriceMinor(), p.getCompareAtMinor(), p.getPriceVersion()));
        boolean priceless = back != null && back.priceMinor() <= 0;
        boolean settled = display.takenBack(p, priceless, actor.userId());
        if (back == null) {
            return !prices.changed(id);
        }
        if (priceless && !settled) {
            return false;                                   // people wait for the card: it stays in the shop with its price
        }
        cards.priceBack(p, back.priceMinor(), back.compareAtMinor(), back.version());
        return true;
    }

    private void expectAgain(Supply s, List<PreorderBatchItem> receipts, Collection<Long> bought) {
        Instant now = clock.instant();
        List<SupplyLine> all = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId());
        Map<Long, List<PreorderBatchItem>> byLine = receipts.stream().collect(Collectors.groupingBy(PreorderBatchItem::getSupplyLineId));
        all.stream().filter(l -> byLine.containsKey(l.getId())).sorted(Comparator.comparing(SupplyLine::getId)).forEach(l -> {
            Map<Boolean, Integer> units = byLine.get(l.getId()).stream().collect(Collectors.partitioningBy(
                    i -> i.getReceiptKind() == PreorderBatchItem.Receipt.REPLACEMENT, Collectors.summingInt(PreorderBatchItem::getQtyArrived)));
            l.expectedAgain(0, units.get(true), now);
            if (l.neverCame(units.get(false), costs.last(l), now) > 0) {
                access.requireFinance();                    // a correction had bought them
            }
        });
        List<SupplyLine> mistaken = all.stream().filter(l -> bought.contains(l.getId())).toList();
        if (mistaken.stream().anyMatch(l -> l.getQtyReceived() + l.getQtyReplaced() > 0)) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);        // more of it was written down since
        }
        purchases.drop(mistaken, now);
        expenses.spread(s.getBatchId(), all);
        s.received(all.stream().anyMatch(l -> l.waiting() > 0));
    }

    private static DomainException.Conflict gone(String goods) {
        return new DomainException.Conflict(SupplyError.PRODUCT_GONE).withDetails(Map.of("goods", goods));
    }
}
