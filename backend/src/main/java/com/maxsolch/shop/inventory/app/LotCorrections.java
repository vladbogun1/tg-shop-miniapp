package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.inventory.infra.StockLotRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Receipts that were written down wrong, when something may have happened to their units already. Only what is still on the shelf is
 * touched: a unit that is sold keeps its lot, and with it its cost.
 */
@Component
public class LotCorrections {

    /** Units one batch line put on the shelf. */
    public record Came(long batchItemId, int qty) {
    }

    /** SHELF — the shelf has fewer; USED — these units are sold or written off; HELD — the shelf would not cover the holds. */
    public enum Refusal { SHELF, USED, HELD }

    /**
     * @param refusal null — done; otherwise nothing is changed
     * @param left    how many could be taken off
     * @param taken   by the batch line
     */
    public record TakenOff(Refusal refusal, int left, Map<Long, Integer> taken) {
    }

    private final StockLotRepository lots;
    private final StockHolds holds;

    public LotCorrections(StockLotRepository lots, StockHolds holds) {
        this.lots = lots;
        this.holds = holds;
    }

    /**
     * {@code units} have never come. Within the caller's transaction, the product row is locked.
     *
     * @param came the receipts they were written down with, the first to lose its units first
     */
    public TakenOff takeOff(Product product, ProductVariant variant, List<Came> came, int units) {
        int stock = variant == null ? product.getStock() : variant.getStock();
        if (stock < units) {
            return new TakenOff(Refusal.SHELF, stock, Map.of());
        }
        Map<Long, List<StockLot>> byItem = lots.findByBatchItemIdIn(came.stream().map(Came::batchItemId).toList()).stream()
                .sorted(Comparator.comparing(StockLot::getId).reversed()).collect(Collectors.groupingBy(StockLot::getBatchItemId));
        Map<Long, Integer> taken = new LinkedHashMap<>();
        int left = units;
        for (Came c : came) {
            int n = Math.min(left, Math.min(c.qty(), onShelf(byItem.getOrDefault(c.batchItemId(), List.of()))));
            if (n > 0) {
                taken.put(c.batchItemId(), n);
                left -= n;
            }
        }
        if (left > 0) {
            return new TakenOff(Refusal.USED, units - left, Map.of());
        }
        int free = stock - holds.heldForOthers(product.getId(), variant == null ? null : variant.getId(), null);
        if (free < units) {
            return new TakenOff(Refusal.HELD, Math.max(0, free), Map.of());
        }
        taken.forEach((item, n) -> shrink(byItem.get(item), n));
        Stock.overwrite(product, variant, stock - units);
        return new TakenOff(null, units, Map.copyOf(taken));
    }

    private static int onShelf(List<StockLot> own) {
        return own.stream().mapToInt(StockLot::getQtyLeft).sum();
    }

    /** A lot nothing has ever been in is not kept. */
    private void shrink(List<StockLot> own, int units) {
        int left = units;
        List<StockLot> gone = new ArrayList<>();
        for (StockLot l : own) {
            int n = Math.min(left, l.getQtyLeft());
            l.setQtyLeft(l.getQtyLeft() - n);
            l.setQtyIn(l.getQtyIn() - n);
            left -= n;
            if (l.getQtyIn() <= 0) {
                gone.add(l);
            }
        }
        lots.saveAll(own);
        lots.deleteAll(gone);
    }
}
