package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.inventory.infra.StockLotRepository;
import com.maxsolch.shop.inventory.domain.LotAllocations;
import com.maxsolch.shop.inventory.infra.StockLotRepository;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * FIFO stock lots (docs/PREORDERS-PLAN.md §5А.2). Called wherever {@code stock} moves, inside the same
 * transaction and under the same product lock ({@code findByIdForUpdate}), so the lots of one product never
 * interleave. It never refuses anything: the stock rules stay in {@code OrderStock}; a unit the lots do not
 * cover (stock that drifted before the ledger) is simply sold «без данных».
 */
@Component
public class LotLedger {

    private final StockLotRepository lots;
    private final Clock clock;

    public LotLedger(StockLotRepository lots, Clock clock) {
        this.lots = lots;
        this.clock = clock;
    }

    /**
     * {@code qty} units leave the shelf in {@link StockLot#SALE_ORDER} (old stock, then oldest lot). With an order line they are recorded on it
     * (cost of that sale); without one (stock lowered by hand) they are just gone.
     */
    public void take(byte[] productId, byte[] variantId, int qty, LotAllocations sale) {
        int left = qty;
        for (StockLot lot : lots.findKey(productId, variantId)) {
            if (left <= 0) {
                break;
            }
            int n = Math.min(lot.getQtyLeft(), left);
            if (n <= 0) {
                continue;
            }
            lot.setQtyLeft(lot.getQtyLeft() - n);
            lots.save(lot);
            left -= n;
            if (sale != null) {
                sale.add(lot.getId(), n, clock.instant());
            }
        }
    }

    /**
     * {@code qty} units come back on the shelf. From an order line they return to the lots they came from,
     * newest allocation first (the units still sold keep the oldest cost); anything the line cannot account
     * for goes to an opening lot of unknown cost (never into one with a typed cost — that would price them).
     */
    public void give(byte[] productId, byte[] variantId, int qty, LotAllocations sale) {
        int left = qty;
        if (sale != null) {
            List<LotAllocations.Share> shares = sale.shares();
            for (int i = shares.size() - 1; i >= 0 && left > 0; i--) {
                LotAllocations.Share a = shares.get(i);
                StockLot lot = lots.findById(a.lotId()).orElse(null);
                if (lot == null) {
                    continue;
                }
                int n = Math.min(a.qty(), left);
                lot.setQtyLeft(lot.getQtyLeft() + n);
                lots.save(lot);
                sale.reduceAt(i, n);
                left -= n;
            }
        }
        if (left > 0) {
            StockLot opening = lots.findKey(productId, variantId).stream()
                    .filter(l -> StockLot.Kind.OPENING.name().equals(l.getKind()) && l.getUnitCostMinor() == null)
                    .findFirst()
                    .orElseGet(() -> newLot(productId, variantId, StockLot.Kind.OPENING, 0));
            opening.setQtyLeft(opening.getQtyLeft() + left);
            opening.setQtyIn(Math.max(opening.getQtyIn(), opening.getQtyLeft()));
            lots.save(opening);
        }
    }

    /** An arrival of a batch line: a new lot whose cost comes from the batch. */
    public StockLot receive(byte[] productId, byte[] variantId, long batchItemId, int qty) {
        StockLot lot = newLot(productId, variantId, StockLot.Kind.BATCH, qty);
        lot.setBatchItemId(batchItemId);
        lot.setReceiptUnitId(batchItemId);
        return lots.save(lot);
    }

    /**
     * Units nobody expected were found on the shelf: a lot of their own.
     *
     * @param cost  what a unit of the last known lot cost; null — nothing is known
     * @param extra the delivery inside it
     */
    public StockLot found(byte[] productId, byte[] variantId, int qty, Long cost, Long extra) {
        StockLot lot = newLot(productId, variantId, StockLot.Kind.MANUAL, qty);
        lot.setUnitCostMinor(cost);
        lot.setUnitExtraMinor(cost == null ? null : extra);
        lot.setCostGuessed(cost != null);
        return lots.save(lot);
    }

    /** Units that came broken: a lot nothing can be sold from. */
    public StockLot receiveBroken(byte[] productId, byte[] variantId, long batchItemId, int qty) {
        StockLot lot = receive(productId, variantId, batchItemId, qty);
        lot.setQtyLeft(0);
        return lots.save(lot);
    }

    /**
     * {@code qty} units on the shelf of {@code from} turn out to have come with a batch line: they move to that
     * line's lot (made when the line has none yet). The shelf total does not change.
     */
    public StockLot reattach(StockLot from, int qty, long batchItemId) {
        shrink(from, qty);
        StockLot to = lots.findKey(from.getProductId(), from.getVariantId()).stream()
                .filter(l -> l.getBatchItemId() != null && l.getBatchItemId() == batchItemId)
                .findFirst()
                .orElseGet(() -> {
                    StockLot l = newLot(from.getProductId(), from.getVariantId(), StockLot.Kind.BATCH, 0);
                    l.setBatchItemId(batchItemId);
                    return l;
                });
        to.setQtyIn(to.getQtyIn() + qty);
        to.setQtyLeft(to.getQtyLeft() + qty);
        return lots.save(to);
    }

    /**
     * {@code qty} units on the shelf of {@code from} become a lot of their own (same kind, sold in its turn), so
     * they can get a cost of their own. The shelf total does not change.
     */
    public StockLot split(StockLot from, int qty) {
        shrink(from, qty);
        StockLot part = newLot(from.getProductId(), from.getVariantId(), StockLot.Kind.valueOf(from.getKind()), qty);
        part.setFifoOriginId(from.place());
        return lots.save(part);
    }

    private void shrink(StockLot from, int qty) {
        if (qty <= 0 || qty > from.getQtyLeft()) {
            throw new IllegalArgumentException("lot " + from.getId() + " has " + from.getQtyLeft() + " units, not " + qty);
        }
        from.setQtyLeft(from.getQtyLeft() - qty);
        from.setQtyIn(from.getQtyIn() - qty);
        lots.save(from);
    }

    /**
     * How far the lots of one line (a variant, or the product when {@code variantId} is null) moved;
     * {@code added} = the MANUAL lot a raise made (null for a cut).
     */
    public record LineChange(byte[] variantId, int diff, StockLot added) {
    }

    /**
     * After the admin edits a product: every lot key matches the stock again — a raise becomes a MANUAL lot
     * (cost unknown), a cut leaves the oldest lots, lots of removed variants are emptied.
     *
     * @return the live lines whose lots moved (+ a raise, − a cut), so the caller can tell the pre-order queue
     */
    public List<LineChange> syncProduct(Product p) {
        boolean variants = p.hasVariants();
        Set<String> live = new HashSet<>();
        List<LineChange> moved = new ArrayList<>();
        if (variants) {
            for (ProductVariant v : p.getVariants()) {
                if (v.getId() != null) {
                    note(moved, line(p.getId(), v.getId(), v.getStock()));
                    live.add(Arrays.toString(v.getId()));
                }
            }
        } else {
            note(moved, line(p.getId(), null, p.getStock()));
        }
        for (StockLot lot : lots.findOfProduct(p.getId())) {
            boolean stale = variants
                    ? lot.getVariantId() == null || !live.contains(Arrays.toString(lot.getVariantId()))
                    : lot.getVariantId() != null;
            if (stale && lot.getQtyLeft() != 0) {
                lot.setQtyLeft(0);
                lots.save(lot);
            }
        }
        return moved;
    }

    /** Lots of a product without variants become the lots of its first variant, the empty ones too: a return finds them there. */
    public void giveToVariant(byte[] productId, byte[] variantId) {
        List<StockLot> loose = lots.findKey(productId, null);
        loose.forEach(l -> l.setVariantId(variantId));
        lots.saveAll(loose);
    }

    private static void note(List<LineChange> moved, LineChange c) {
        if (c.diff() != 0) {
            moved.add(c);
        }
    }

    /** Σ qtyLeft of one key becomes {@code stock}; returns by how much it moved. */
    public int sync(byte[] productId, byte[] variantId, int stock) {
        return line(productId, variantId, stock).diff();
    }

    private LineChange line(byte[] productId, byte[] variantId, int stock) {
        int onLots = lots.findKey(productId, variantId).stream().mapToInt(StockLot::getQtyLeft).sum();
        int diff = Math.max(0, stock) - onLots;
        StockLot added = null;
        if (diff > 0) {
            added = lots.save(newLot(productId, variantId, StockLot.Kind.MANUAL, diff));
        } else if (diff < 0) {
            take(productId, variantId, -diff, null);
        }
        return new LineChange(variantId, diff, added);
    }

    // ------------------------------------------------------------------ reads for procurement and finance

    /** Lots of one product (all variants), in sale order. */
    public List<StockLot> lotsOfProduct(byte[] productId) {
        return lots.findOfProduct(productId);
    }

    /** Lots of one product (variant), in sale order; {@code variantId} null = a product without variants. */
    public List<StockLot> lotsOfLine(byte[] productId, byte[] variantId) {
        return lots.findKey(productId, variantId);
    }

    /** Lots with units still on the shelf. */
    public List<StockLot> lotsOnShelf() {
        return lots.findByQtyLeftGreaterThan(0);
    }

    public List<StockLot> allLots() {
        return lots.findAll();
    }

    public List<StockLot> lotsByIds(Collection<Long> ids) {
        return lots.findAllById(ids);
    }

    /** The lots that arrivals of these batch lines made. */
    public List<StockLot> lotsOfBatchItems(Collection<Long> batchItemIds) {
        return lots.findByBatchItemIdIn(batchItemIds);
    }

    public void saveLots(Collection<StockLot> changed) {
        lots.saveAll(changed);
    }

    private static StockLot newLot(byte[] productId, byte[] variantId, StockLot.Kind kind, int qty) {
        StockLot lot = new StockLot();
        lot.setProductId(productId);
        lot.setVariantId(variantId);
        lot.setKind(kind.name());
        lot.setQtyIn(qty);
        lot.setQtyLeft(qty);
        return lot;
    }
}
