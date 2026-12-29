package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.domain.SoldLots;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.inventory.infra.StockLotRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A receipt that turned out to be wrong is taken off the shelf together with its lots, as if it had never been — only while nothing
 * has happened to the units. Anything sold, written off, moved to another receipt or promised to a person stays where it is.
 */
@Component
public class ReceivedUnits {

    /** What one batch line put on the shelf; broken units have a lot nothing is left of. */
    public record Received(long batchItemId, int qty, boolean broken) {
    }

    /** USED — some units are no longer the ones that came; HELD — the shelf would not cover the holds. */
    public enum Refusal { USED, HELD }

    private final StockLotRepository lots;
    private final SoldLots sales;
    private final StockHolds holds;

    public ReceivedUnits(StockLotRepository lots, SoldLots sales, StockHolds holds) {
        this.lots = lots;
        this.sales = sales;
        this.holds = holds;
    }

    /**
     * Within the caller's transaction, the product row is locked.
     *
     * @param together every batch line that goes in the same transaction, of other goods too: a part split off by a correction goes with them
     * @return null — done; otherwise nothing is changed
     */
    public Refusal takeBack(Product product, ProductVariant variant, List<Received> units, Set<Long> together) {
        Map<Long, Received> byItem = units.stream().collect(Collectors.toMap(Received::batchItemId, Function.identity()));
        List<StockLot> own = lots.findByBatchItemIdIn(byItem.keySet());
        List<Long> ids = own.stream().map(StockLot::getId).toList();
        boolean asTheyCame = own.size() == units.size() && own.stream().allMatch(l -> {
            Received r = byItem.get(l.getBatchItemId());
            return l.getQtyIn() == r.qty() && l.getQtyLeft() == (r.broken() ? 0 : r.qty());
        });
        boolean splitOff = lots.findByFifoOriginIdIn(ids).stream().anyMatch(l -> l.getBatchItemId() == null || !together.contains(l.getBatchItemId()));
        if (!asTheyCame || splitOff || sales.sold(ids)) {
            return Refusal.USED;
        }
        int back = units.stream().filter(r -> !r.broken()).mapToInt(Received::qty).sum();
        int stock = (variant == null ? product.getStock() : variant.getStock()) - back;
        if (stock < 0) {
            return Refusal.USED;
        }
        if (back > 0 && stock < holds.heldForOthers(product.getId(), variant == null ? null : variant.getId(), null)) {
            return Refusal.HELD;
        }
        Stock.overwrite(product, variant, stock);
        lots.deleteAll(own);
        return null;
    }
}
