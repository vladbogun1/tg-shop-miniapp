package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.BatchQueue.HandOut;
import com.maxsolch.shop.procurement.domain.BatchQueue.Standing;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Units;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What receiving a box would do to the shop as it is now. The preview and the receiving itself go through here, so a person agrees to
 * exactly what is done; {@link Calculated#state} tells one calculation from another.
 */
@Component
class ReceiptCalculation {

    /** Grows when the rules of the receiving change: a preview made by the old ones is no longer good. */
    private static final int RULES = 1;

    /**
     * @param tag       the price of the card now
     * @param suggested the price by the purchase of the dearest variant of the card in this supply; null — it is free
     * @param unit      the purchase of the dearest unit that goes on the shelf; null — none does
     * @param basis     what a decision about the price stands on; not for the client as it is
     */
    record Position(Row row, Product product, ProductVariant variant, Tag tag, Long suggested, Long unit, String basis, Standing queue, HandOut handOut,
                    int stock) {
    }

    /** @param positions of the rows whose goods are in the catalogue, in the order products are locked */
    record Calculated(ReceiptPlan plan, List<Position> positions, String state) {
        Map<String, Position> byGoods() {
            return positions.stream().collect(Collectors.toMap(p -> p.row().goods(), Function.identity()));
        }
    }

    private final PreorderBatchItemRepository items;
    private final Products products;
    private final BatchQueue queue;
    private final SupplyJson json;

    ReceiptCalculation(PreorderBatchItemRepository items, Products products, BatchQueue queue, SupplyJson json) {
        this.items = items;
        this.products = products;
        this.queue = queue;
        this.json = json;
    }

    /**
     * @param own  the lines of the supply that are goods, in the order of the documents
     * @param lock the products and their queues stay as they are until the end of the transaction
     */
    Calculated of(List<SupplyLine> own, SupplyBox box, PreorderBatch batch, boolean finished, boolean lock) {
        ReceiptPlan plan = ReceiptPlan.of(expected(own), json.read(box.getCounts(), BoxCounts.class).forPlan(), finished);
        List<Row> known = plan.rows().stream().filter(r -> !BoxCounts.unknown(r.goods())).sorted(Comparator.comparing(Row::goods)).toList();
        Map<UUID, Product> cards = cards(known, lock);
        List<Position> out = new ArrayList<>();
        for (Row r : known) {
            out.add(position(r, cards, own, batch, lock));
        }
        return new Calculated(plan, out, state(plan, out, box, batch, finished));
    }

    private List<Expected> expected(List<SupplyLine> own) {
        Map<Long, List<Units>> taken = items.findBySupplyLineIdIn(own.stream().map(SupplyLine::getId).toList()).stream().filter(i -> !i.plan())
                .collect(Collectors.groupingBy(PreorderBatchItem::getSupplyLineId,
                        Collectors.mapping(i -> new Units(i.getUnitFrom(), i.getQtyArrived()), Collectors.toList())));
        List<Expected> out = new ArrayList<>();
        for (SupplyLine l : own) {
            List<Units> units = taken.getOrDefault(l.getId(), List.of());
            if (units.stream().mapToInt(Units::qty).sum() != l.getQtyReceived() + l.getQtyReplaced()) {
                throw new IllegalStateException("line " + l.getId() + " and its receipts differ");
            }
            out.add(new Expected(l.getId(), BoxGoods.key(l), out.size(), l.getQtyOrdered(), l.getQtyClosed(), l.getNetUahMinor(), units));
        }
        return out;
    }

    /** Locked in the order of the text of the id, like everywhere: two receivings, or one and a checkout, cannot deadlock. */
    private Map<UUID, Product> cards(List<Row> known, boolean lock) {
        Map<UUID, Product> out = new HashMap<>();
        known.stream().map(r -> BoxGoods.parse(r.goods()).productId()).distinct().sorted(Comparator.comparing(UUID::toString)).forEach(id -> {
            byte[] key = UuidUtil.toBytes(id);
            (lock ? products.findByIdForUpdate(key) : products.findById(key)).ifPresent(p -> out.put(id, p));
        });
        return out;
    }

    private Position position(Row r, Map<UUID, Product> cards, List<SupplyLine> own, PreorderBatch batch, boolean lock) {
        Choice c = BoxGoods.parse(r.goods());
        Product p = cards.get(c.productId());
        byte[] variantId = UuidUtil.toBytes(c.variantId());
        ProductVariant v = p == null ? null : p.variant(variantId);
        if (p == null || (variantId == null ? p.hasVariants() : v == null)) {
            throw new DomainException.Conflict(SupplyError.PRODUCT_GONE).withDetails(Map.of("goods", r.goods()));
        }
        Tag tag = new Tag(p.getPriceMinor(), p.getCompareAtMinor(), p.getPriceVersion());
        List<SupplyLine> paid = own.stream().filter(l -> c.productId().equals(l.product()) && l.getNetUahMinor() > 0).toList();
        Long suggested = SupplyCardValues.suggested(paid);
        List<Receipt> whole = r.receipts().stream().filter(x -> !x.damaged()).toList();
        Long unit = whole.isEmpty() ? null : whole.stream().mapToLong(Receipt::unitMinor).max().getAsLong();
        int stock = Lines.stockOf(p, v);
        Standing standing = queue.standing(p.getId(), variantId, lock);
        HandOut h = r.accepted() == 0 || !onSale(p) ? new HandOut(0, 0, 0, 0, stock + r.accepted())
                : queue.preview(p.getId(), variantId, stock + r.accepted(), batch.distributionEnum());
        return new Position(r, p, v, tag, suggested, unit, tag + "|" + suggested + "|" + whole, standing, h, stock);
    }

    /** Goods nobody sees are kept for nobody and announced to nobody. */
    static boolean onSale(Product p) {
        return p.isActive() && !p.isArchived();
    }

    private static String state(ReceiptPlan plan, List<Position> positions, SupplyBox box, PreorderBatch batch, boolean finished) {
        return RULES + "|" + box.getId() + "|" + finished + "|" + batch.getDistribution() + "|" + batch.getHoldHours() + "|" + plan + "|"
                + positions.stream().map(p -> p.row().goods() + ":" + p.basis() + ":" + p.stock() + ":" + onSale(p.product()) + ":" + p.queue().state()
                + ":" + p.handOut()).toList();
    }
}
