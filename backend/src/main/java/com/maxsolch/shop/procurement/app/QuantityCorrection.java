package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotCorrections;
import com.maxsolch.shop.inventory.app.LotCorrections.Came;
import com.maxsolch.shop.inventory.app.LotCorrections.TakenOff;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * «Не то количество»: how many units of the line have really come. Fewer — those on the shelf that never came go off it and are expected
 * again; more — they are put next to the rest at the price of the rest. What is sold is not touched.
 */
@Component
class QuantityCorrection implements CorrectionStep {

    private static final int MOST = 100_000;

    private final PurchasePrices prices;
    private final PreorderBatchItemRepository items;
    private final SupplyLineRepository lines;
    private final SupplyBoxRepository boxes;
    private final Products products;
    private final LotCorrections lots;
    private final ReceiptCalculation calculation;
    private final ReceiptShelf shelf;
    private final ReceiptExpenses expenses;
    private final SupplyAccess access;

    QuantityCorrection(PurchasePrices prices, PreorderBatchItemRepository items, SupplyLineRepository lines, SupplyBoxRepository boxes, Products products,
                       LotCorrections lots, ReceiptCalculation calculation, ReceiptShelf shelf, ReceiptExpenses expenses,
                       SupplyAccess access) {
        this.prices = prices;
        this.items = items;
        this.lines = lines;
        this.boxes = boxes;
        this.products = products;
        this.lots = lots;
        this.calculation = calculation;
        this.shelf = shelf;
        this.expenses = expenses;
        this.access = access;
    }

    @Override
    public SupplyCorrectionKind kind() {
        return SupplyCorrectionKind.QTY;
    }

    @Override
    public List<UUID> goods(Work w) {
        return List.of(SupplyCorrections.line(w).product());
    }

    @Override
    public Righted apply(Work w) {
        SupplyLine l = SupplyCorrections.line(w);
        Integer units = w.asked().units();
        if (units == null || units < 0 || units > MOST) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
        int was = l.getQtyReceived();
        if (units == was) {
            return null;
        }
        List<PreorderBatchItem> came = prices.of(List.of(l.getId())).stream()
                .filter(i -> i.getReceiptKind() != PreorderBatchItem.Receipt.REPLACEMENT && i.getQtyArrived() != null && i.getQtyArrived() > 0).toList();
        if (came.isEmpty()) {
            throw new DomainException.Conflict(SupplyError.NOT_RECEIVED);
        }
        expenses.spread(w.batch().getId(), w.own());                 // an expense of the old screen may be named for a receipt that is about to go
        prices.inHryvnias(w.batch(), w.own(), w.now());
        List<String> warnings = units < was ? fewer(w, l, came, was - units) : more(w, l, came, units - was);
        lines.saveAll(w.own());
        return new Righted(SupplyCorrections.name(l), l.getId(), String.valueOf(was), String.valueOf(units), warnings);
    }

    private List<String> fewer(Work w, SupplyLine l, List<PreorderBatchItem> came, int units) {
        Product p = products.findByIdForUpdate(l.getProductId()).orElseThrow(() -> gone(l));
        ProductVariant v = l.getVariantId() == null ? null : p.variant(l.getVariantId());
        if (l.getVariantId() == null ? p.hasVariants() : v == null) {
            throw gone(l);
        }
        List<PreorderBatchItem> last = came.stream().filter(i -> i.getReceiptKind() != PreorderBatchItem.Receipt.DAMAGED && BoxGoods.key(i).equals(BoxGoods.key(l)))
                .sorted(Comparator.comparing(PreorderBatchItem::getUnitFrom).reversed()).toList();
        TakenOff t = lots.takeOff(p, v, last.stream().map(i -> new Came(i.getId(), i.getQtyArrived())).toList(), units);
        if (t.refusal() != null) {
            throw new DomainException.Conflict(switch (t.refusal()) {
                case SHELF -> SupplyError.NEGATIVE_STOCK;
                case USED -> SupplyError.SALE_PROOF_REQUIRED;
                case HELD -> SupplyError.HOLD_CONFLICT;
            }).withDetails(Map.of("goods", BoxGoods.key(l), "left", t.left()));
        }
        products.save(p);
        for (PreorderBatchItem i : last) {
            int rest = i.getQtyArrived() - t.taken().getOrDefault(i.getId(), 0);
            if (rest == 0) {
                items.delete(i);
            } else {
                i.setQtyArrived(rest);
                i.setQtyOrdered(rest);
                items.save(i);
            }
        }
        l.expectedAgain(units, 0, w.now());
        w.supply().received(w.own().stream().anyMatch(x -> x.waiting() > 0));
        return List.of("EXPECTED_AGAIN");
    }

    /** They came with the units of the line that came last. Above the order it is a purchase. */
    private List<String> more(Work w, SupplyLine l, List<PreorderBatchItem> came, int units) {
        List<String> warnings = new ArrayList<>();
        int bought = units - l.waiting();
        if (bought > 0) {
            access.requireFinance();
            l.grew(bought, w.now());
            warnings.add("LINE_GROWS");
        }
        SupplyBox box = boxes.findById(came.stream().max(Comparator.comparing(PreorderBatchItem::getId)).orElseThrow().getSupplyBoxId()).orElseThrow();
        Expected e = calculation.expected(w.own()).stream().filter(x -> x.lineId() == l.getId()).findFirst().orElseThrow();
        List<Receipt> receipts = ReceiptPlan.more(e, units);
        Row row = new Row(BoxGoods.key(l), State.READY, units, receipts, 0, 0, l.waiting() - units);
        boolean kept = shelf.put(w.supply(), box, w.batch(), w.own(), calculation.of(row, "correction", w.own(), box, w.batch(), true).positions(), Map.of(),
                PreorderBatchItem.Receipt.NORMAL, w.now()).goods().stream().anyMatch(g -> g.heldPeople() > 0);
        if (kept) {
            warnings.add("QUEUE_GETS");
        }
        return warnings;
    }

    private static DomainException.Conflict gone(SupplyLine l) {
        return new DomainException.Conflict(SupplyError.PRODUCT_GONE).withDetails(Map.of("goods", BoxGoods.key(l)));
    }
}
