package com.maxsolch.shop.procurement.app;

import static com.maxsolch.shop.procurement.app.CostingService.pct;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.CostingDtos.LotDto;
import com.maxsolch.shop.procurement.app.CostingDtos.ProductCostDto;
import com.maxsolch.shop.procurement.app.CostingDtos.ReconcileDto;
import com.maxsolch.shop.procurement.app.CostingService.CostBook;
import com.maxsolch.shop.procurement.app.CostingService.UnitCost;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The cost side of the stock lots (§5А.1): a product's lots with their unit costs and «Выровнять» lots with the stock.
 * The batch money is {@link CostingService}, the price of the old stock {@link SupplyOldStock}.
 */
@Service
public class StockLotCosting {

    private final CostingService costing;
    private final Products products;
    private final LotLedger ledger;

    public StockLotCosting(CostingService costing, Products products, LotLedger ledger) {
        this.costing = costing;
        this.products = products;
        this.ledger = ledger;
    }

    @Transactional(readOnly = true)
    public ProductCostDto product(String productId) {
        Product p = products.findById(UuidUtil.toBytes(productId))
                .orElseThrow(() -> new DomainException.NotFound(ProcurementError.PRODUCT_NOT_FOUND));
        List<StockLot> all = ledger.lotsOfProduct(p.getId());
        CostBook book = costing.book(all);
        List<LotDto> out = new ArrayList<>();
        StockLot next = null;
        for (StockLot l : all) {
            if (l.getQtyLeft() <= 0 && l.getQtyIn() <= 0) {
                continue;
            }
            out.add(toDto(p, l, book));
            if (next == null && l.getQtyLeft() > 0) {
                next = l;
            }
        }
        UnitCost cur = book.of(next);
        long price = p.getPriceMinor();
        Long margin = cur.minor() == null || price <= 0 ? null : price - cur.minor();
        int onLots = all.stream().mapToInt(StockLot::getQtyLeft).sum();
        return new ProductCostDto(UuidUtil.toString(p.getId()), price, cur.minor(),
                next == null ? null : cur.preliminary(), margin, margin == null ? null : pct(margin, price),
                margin == null || cur.minor() <= 0 ? null : pct(margin, cur.minor()), p.getStock(), onLots, out);
    }

    /** A lot with its cost split into purchase + delivery: from the batch line, or as the admin typed it. */
    private static LotDto toDto(Product p, StockLot l, CostBook book) {
        ProductVariant v = p.variant(l.getVariantId());
        UnitCost c = book.of(l);
        PreorderBatch b = book.batchOf(l);
        PreorderBatchItem item = book.itemOf(l);
        Long purchase;
        Long extra;
        if (l.batch()) {
            BatchCost.LineCost lc = book.lineCostOf(l);
            purchase = lc == null ? null : lc.purchaseUnitMinor();
            extra = lc == null ? null : lc.extraUnitMinor();
        } else {
            extra = c.minor() == null ? null : l.getUnitExtraMinor();
            purchase = c.minor() == null ? null : c.minor() - (extra == null ? 0 : extra);
        }
        return new LotDto(l.getId(), l.getVariantId() == null ? null : UuidUtil.toString(l.getVariantId()),
                v == null ? null : v.getName(), l.getKind(), b == null ? null : b.getId(),
                b == null ? null : b.getTitle(), l.getQtyIn(), l.getQtyLeft(), c.minor(), c.preliminary(),
                l.getCreatedAt(), l.getBatchItemId(), purchase, extra, b == null ? null : b.getCurrency(),
                item == null ? null : item.getUnitPriceFx(), b == null ? null : b.getFxRate(),
                b == null ? null : item.cameAt(b));
    }

    /** «Выровнять»: every product's lots match its stock again (drift from before the ledger, SQL fixes). */
    @Transactional
    public ReconcileDto reconcile() {
        Map<String, Integer> onLots = new HashMap<>();
        for (StockLot l : ledger.allLots()) {
            onLots.merge(Lines.key(l.getProductId(), l.getVariantId()), l.getQtyLeft(),
                    Integer::sum);
        }
        int keys = 0;
        List<String> details = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Product p : products.findAll()) {
            boolean variants = p.hasVariants();
            boolean drift = false;
            if (variants) {
                for (ProductVariant v : p.getVariants()) {
                    String key = Lines.key(p.getId(), v.getId());
                    seen.add(key);
                    keys++;
                    if (onLots.getOrDefault(key, 0) != v.getStock()) {
                        drift = true;
                        details.add(p.getTitle() + " (" + v.getName() + "): партии " + onLots.getOrDefault(key, 0)
                                + " → склад " + v.getStock());
                    }
                }
            } else {
                String key = Lines.key(p.getId(), null);
                seen.add(key);
                keys++;
                if (onLots.getOrDefault(key, 0) != p.getStock()) {
                    drift = true;
                    details.add(p.getTitle() + ": партии " + onLots.getOrDefault(key, 0) + " → склад " + p.getStock());
                }
            }
            if (drift) {
                ledger.syncProduct(p);
            }
        }
        return new ReconcileDto(keys, details.size(), details.size() > 50 ? details.subList(0, 50) : details);
    }
}
