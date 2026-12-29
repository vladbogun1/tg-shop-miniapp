package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductShelf;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotCorrections.Came;
import com.maxsolch.shop.inventory.app.WrongGoods;
import com.maxsolch.shop.inventory.app.WrongGoods.Plan;
import com.maxsolch.shop.inventory.app.WrongGoods.Side;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplySoldGoods;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * «Не тот товар»: units of a line were received as other goods than they are. They become the right goods with the purchase, the date and
 * the turn they had. When all of them were wrong, so were the words of the supplier.
 */
@Component
class GoodsCorrection implements CorrectionStep {

    /** Units of the old screen have no numbers: they are in the order they were written down. */
    private static final Comparator<PreorderBatchItem> LAST_FIRST = Comparator
            .comparing(PreorderBatchItem::getUnitFrom, Comparator.nullsFirst(Comparator.<Integer>naturalOrder())).thenComparing(PreorderBatchItem::getId).reversed();

    private final PurchasePrices prices;
    private final PreorderBatchItemRepository items;
    private final SupplyLineRepository lines;
    private final Products products;
    private final BoxGoods names;
    private final WrongGoods wrong;
    private final BatchQueue queue;
    private final ProductShelf shelf;
    private final ReceiptExpenses expenses;
    private final LaterPrices later;
    private final SupplyAccess access;

    GoodsCorrection(PurchasePrices prices, PreorderBatchItemRepository items, SupplyLineRepository lines, Products products, BoxGoods names,
                    WrongGoods wrong, BatchQueue queue, ProductShelf shelf, ReceiptExpenses expenses, LaterPrices later, SupplyAccess access) {
        this.prices = prices;
        this.items = items;
        this.lines = lines;
        this.products = products;
        this.names = names;
        this.wrong = wrong;
        this.queue = queue;
        this.shelf = shelf;
        this.expenses = expenses;
        this.later = later;
        this.access = access;
    }

    @Override
    public SupplyCorrectionKind kind() {
        return SupplyCorrectionKind.GOODS;
    }

    @Override
    public Set<UUID> orders(Work w) {
        return answers(w).keySet();
    }

    @Override
    public List<UUID> goods(Work w) {
        names.requireSold(w.asked().instead());
        return Stream.of(from(w), w.asked().instead()).map(g -> BoxGoods.parse(g).productId()).toList();
    }

    @Override
    public Righted apply(Work w) {
        SupplyLine l = SupplyCorrections.line(w);
        String from = from(w);
        String to = w.asked().instead();
        if (from.equals(to)) {
            return null;
        }
        List<PreorderBatchItem> all = prices.of(List.of(l.getId())).stream().filter(i -> i.getQtyArrived() != null && i.getQtyArrived() > 0)
                .sorted(Comparator.comparing(PreorderBatchItem::getId)).toList();
        List<PreorderBatchItem> whole = all.stream().filter(i -> i.getReceiptKind() != PreorderBatchItem.Receipt.DAMAGED).toList();
        List<PreorderBatchItem> came = whole.stream().filter(i -> BoxGoods.key(i).equals(from)).toList();
        int most = came.stream().mapToInt(PreorderBatchItem::getQtyArrived).sum();
        if (most == 0) {
            throw new DomainException.Conflict(SupplyError.NOT_RECEIVED);
        }
        int units = w.asked().units() == null ? most : w.asked().units();
        if (units < 1 || units > most) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
        Map<UUID, Boolean> answers = answers(w);
        if (!answers.isEmpty()) {
            access.requireFinance();
        }
        Side a = side(from);
        Side b = side(to);
        List<PreorderBatchItem> last = came.stream().sorted(LAST_FIRST).toList();
        Plan plan = wrong.plan(a, last.stream().map(i -> new Came(i.getId(), i.getQtyArrived())).toList(), units, answers);
        requirePossible(plan, from);
        int moved = plan.units().values().stream().mapToInt(n -> n).sum();
        if (moved == 0) {
            return null;                                             // everything is sold, and the orders are a matter of their own
        }
        expenses.spread(w.batch().getId(), w.own());                 // an expense of the old screen may be named for a receipt
        PurchasePrices.number(all);
        boolean cheap = belowPurchase(w.batch(), b, last.getFirst());
        SupplyReceiptPrice ask = a.product() == b.product() ? null : priced(w, l, to, last, plan.units());
        last.stream().filter(i -> plan.units().containsKey(i.getId())).forEach(i -> move(i, b, plan.units().get(i.getId())));
        wrong.count(a, b, moved);
        products.save(a.product());
        products.save(b.product());
        List<String> warnings = given(w.batch(), b, cheap, units - moved);
        byte[] words = null;
        if (units == most && whole.size() == came.size()) {
            words = l.getMemoryKey();
            Choice c = BoxGoods.parse(to);
            l.means(SupplyLine.Link.CHOSEN, c.productId(), c.variantId());
            lines.save(l);
        }
        Map<String, Face> faces = names.faces(List.of(from, to));
        return new Righted(SupplyCorrections.name(l), l.getId(), called(faces.get(from)), called(faces.get(to)), warnings, words, ask);
    }

    /** Another card gets on the shelf: a person says what it will be sold for. The variants of a card share a price that was agreed to. */
    private SupplyReceiptPrice priced(Work w, SupplyLine l, String to, List<PreorderBatchItem> last, Map<Long, Integer> units) {
        List<PreorderBatchItem> moved = last.stream().filter(i -> units.containsKey(i.getId())).toList();
        BigDecimal rate = BatchCost.rateOf(w.batch().getCurrency(), w.batch().getFxRate());
        List<Receipt> receipts = moved.stream().map(i -> new Receipt(l.getId(), i.getUnitFrom() + i.getQtyArrived() - units.get(i.getId()), units.get(i.getId()),
                rate == null || i.getUnitPriceFx() == null ? 0 : BatchCost.toUah(i.getUnitPriceFx(), rate), false)).toList();
        SupplyBox box = later.box(moved.getFirst().getSupplyBoxId());
        Position p = later.position(w, box, to, receipts, l.waiting());
        SupplyReceiptPrice ask = later.asked(w, p);
        later.agree(w, box, p);
        return ask;
    }

    private static boolean belowPurchase(PreorderBatch batch, Side b, PreorderBatchItem bought) {
        BigDecimal rate = BatchCost.rateOf(batch.getCurrency(), batch.getFxRate());
        return rate != null && bought.getUnitPriceFx() != null && b.product().getPriceMinor() < BatchCost.toUah(bought.getUnitPriceFx(), rate);
    }

    /** The right goods are on the shelf: whoever waits for them is served, and a card that waited for them is shown. */
    private List<String> given(PreorderBatch batch, Side b, boolean cheap, int kept) {
        List<String> warnings = new ArrayList<>();
        if (kept > 0) {
            warnings.add("ORDERS_NAME_OTHER_GOODS");
        }
        if (ReceiptCalculation.onSale(b.product())
                && queue.handOut(b.product(), b.variant(), batch.getId(), batch.distributionEnum(), batch.getHoldHours(), false).heldPeople() > 0) {
            warnings.add("QUEUE_GETS");
        }
        if (shelf.arrived(b.product())) {
            warnings.add("SHOWN");
        }
        if (cheap) {
            warnings.add(SupplyCorrectionViews.BELOW_PURCHASE);
        }
        return warnings;
    }

    private static void requirePossible(Plan p, String goods) {
        if (p.refusal() != null) {
            throw new DomainException.Conflict(switch (p.refusal()) {
                case SHELF -> SupplyError.NEGATIVE_STOCK;
                case USED -> SupplyError.SALE_PROOF_REQUIRED;
                case HELD -> SupplyError.HOLD_CONFLICT;
            }).withDetails(Map.of("goods", goods, "left", p.left(), "orders", p.orders().stream().map(UUID::toString).toList()));
        }
    }

    private void move(PreorderBatchItem i, Side b, int units) {
        if (units == i.getQtyArrived() && wrong.whole(i.getId(), units)) {
            goodsOf(i, b);
            items.save(i);
            wrong.move(i.getId(), i.getId(), b, units);
            return;
        }
        int rest = i.getQtyArrived() - units;
        int from = i.getUnitFrom() + rest;
        i.setQtyArrived(rest);
        i.setQtyOrdered(rest);
        if (rest == 0) {
            i.setUnitFrom(null);                                     // it stays only for the units its old lot has besides
        }
        items.saveAndFlush(i);
        PreorderBatchItem part = new PreorderBatchItem();
        part.setBatchId(i.getBatchId());
        goodsOf(part, b);
        part.setQtyOrdered(units);
        part.setQtyArrived(units);
        part.setUnitPriceFx(i.getUnitPriceFx());
        part.setWeightG(i.getWeightG());
        part.setManualExtraMinor(0L);
        part.setSupplyLineId(i.getSupplyLineId());
        part.setSupplyBoxId(i.getSupplyBoxId());
        part.setUnitFrom(from);
        part.setPartOfId(i.getPartOfId() == null ? i.getId() : i.getPartOfId());
        part.setReceiptKind(i.getReceiptKind());
        part.setPhysicalAt(i.getPhysicalAt());
        wrong.move(i.getId(), items.save(part).getId(), b, units);
    }

    private static void goodsOf(PreorderBatchItem i, Side b) {
        i.setProductId(b.product().getId());
        i.setVariantId(b.variant() == null ? null : b.variant().getId());
    }

    private Side side(String goods) {
        Choice c = BoxGoods.parse(goods);
        Product p = products.findByIdForUpdate(UuidUtil.toBytes(c.productId())).orElseThrow(() -> gone(goods));
        ProductVariant v = c.variantId() == null ? null : p.variant(UuidUtil.toBytes(c.variantId()));
        if (c.variantId() == null ? p.hasVariants() : v == null) {
            throw gone(goods);
        }
        return new Side(p, v);
    }

    private static String from(Work w) {
        return w.asked().goods() == null ? BoxGoods.key(SupplyCorrections.line(w)) : w.asked().goods();
    }

    private static Map<UUID, Boolean> answers(Work w) {
        Map<UUID, Boolean> out = new HashMap<>();
        for (SupplySoldGoods s : w.asked().sales() == null ? List.<SupplySoldGoods>of() : w.asked().sales()) {
            if (s == null || s.orderId() == null || out.put(s.orderId(), s.corrected()) != null) {
                throw new DomainException.BadRequest(SupplyError.VALIDATION);
            }
        }
        return out;
    }

    private static String called(Face f) {
        return f == null ? null : Stream.of(f.title(), f.variant()).filter(x -> x != null).collect(Collectors.joining(" · "));
    }

    private static DomainException.Conflict gone(String goods) {
        return new DomainException.Conflict(SupplyError.PRODUCT_GONE).withDetails(Map.of("goods", goods));
    }
}
