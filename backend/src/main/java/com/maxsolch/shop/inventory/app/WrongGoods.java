package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotCorrections.Came;
import com.maxsolch.shop.inventory.app.LotCorrections.Refusal;
import com.maxsolch.shop.inventory.domain.SoldLots;
import com.maxsolch.shop.inventory.domain.SoldLots.Sale;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.inventory.infra.StockLotRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Units that were put on the shelf as goods A turn out to be goods B. What is on the shelf is moved with its cost and its turn. What an
 * order has already taken is settled by what its customer has really got: other units of A — the sale takes its cost from them and the
 * unit is free to be B; or this very B — the sale keeps the lot it has, the order is a matter of its own. A sale never points to a lot
 * of other goods: a return would put the unit back as something it is not.
 */
@Component
public class WrongGoods {

    /** One side of the exchange: a card locked by the caller, with its variant. */
    public record Side(Product product, ProductVariant variant) {
        byte[] variantId() {
            return variant == null ? null : variant.getId();
        }

        int stock() {
            return variant == null ? product.getStock() : variant.getStock();
        }
    }

    /**
     * @param refusal null — it can be done
     * @param left    how many could be moved
     * @param orders  that have the rest and nothing is said about
     * @param units   to move, by the batch line; the sales are settled already
     */
    public record Plan(Refusal refusal, int left, Set<UUID> orders, Map<Long, Integer> units) {
    }

    private final StockLotRepository lots;
    private final SoldLots sales;
    private final StockHolds holds;

    public WrongGoods(StockLotRepository lots, SoldLots sales, StockHolds holds) {
        this.lots = lots;
        this.sales = sales;
        this.holds = holds;
    }

    /** The orders that are about to be settled: before the products are locked. */
    public void hold(Collection<UUID> orders) {
        sales.hold(orders);
    }

    /**
     * Within the caller's transaction, both products are locked. After a refusal the transaction is to be rolled back.
     *
     * @param came  the receipts in question, the first to lose its units first
     * @param units how many of them are B
     * @param gotB  by the order: true — its customer has got B, false — another unit of A
     */
    public Plan plan(Side a, List<Came> came, int units, Map<UUID, Boolean> gotB) {
        List<StockLot> own = lots.findByBatchItemIdIn(came.stream().map(Came::batchItemId).toList());
        int short0 = units - onShelf(came, own).values().stream().mapToInt(n -> n).sum();
        int kept = 0;
        if (short0 > 0) {
            Settled s = settle(a, own, short0, gotB);
            if (s.missing() > 0) {
                return new Plan(Refusal.USED, units - s.missing(), s.unknown(), Map.of());
            }
            kept = s.kept();
        }
        int moving = units - kept;
        if (a.stock() < moving) {
            return new Plan(Refusal.SHELF, a.stock(), Set.of(), Map.of());
        }
        int free = a.stock() - holds.heldForOthers(a.product().getId(), a.variantId(), null);
        return free < moving ? new Plan(Refusal.HELD, Math.max(0, free), Set.of(), Map.of()) : possible(byItem(came, own, moving), units, moving);
    }

    private static Plan possible(Map<Long, Integer> byItem, int units, int moving) {
        int there = byItem.values().stream().mapToInt(n -> n).sum();
        return there < moving ? new Plan(Refusal.USED, units - moving + there, Set.of(), Map.of()) : new Plan(null, units, Set.of(), byItem);
    }

    /** What is still there of every receipt. A lot of the old shop may hold more than has come with it: the rest is not of the receipt. */
    private static Map<Long, Integer> onShelf(List<Came> came, List<StockLot> own) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        came.forEach(c -> out.put(c.batchItemId(),
                Math.min(c.qty(), own.stream().filter(l -> l.getBatchItemId() == c.batchItemId()).mapToInt(StockLot::getQtyLeft).sum())));
        return out;
    }

    /** Whether the receipt is nothing but these units, so that its lot may become other goods as it is. */
    public boolean whole(long batchItemId, int units) {
        List<StockLot> own = lots.findByBatchItemIdIn(List.of(batchItemId));
        return own.stream().allMatch(l -> l.getQtyIn() == l.getQtyLeft()) && own.stream().mapToInt(StockLot::getQtyIn).sum() == units;
    }

    private static Map<Long, Integer> byItem(List<Came> came, List<StockLot> own, int units) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        int left = units;
        for (Map.Entry<Long, Integer> e : onShelf(came, own).entrySet()) {
            int n = Math.min(left, e.getValue());
            if (n > 0) {
                out.put(e.getKey(), n);
                left -= n;
            }
        }
        return out;
    }

    /**
     * @param missing nothing explains them
     * @param kept    stay as they were sold
     */
    private record Settled(int missing, int kept, Set<UUID> unknown) {
    }

    private Settled settle(Side a, List<StockLot> own, int units, Map<UUID, Boolean> gotB) {
        Map<Long, StockLot> byId = new LinkedHashMap<>();
        own.forEach(l -> byId.put(l.getId(), l));
        List<StockLot> others = new ArrayList<>(lots.findKey(a.product().getId(), a.variantId()));
        others.removeIf(l -> byId.containsKey(l.getId()));
        Set<UUID> unknown = new LinkedHashSet<>();
        int left = units;
        int kept = 0;
        for (Sale s : sales.salesOf(byId.keySet())) {
            Boolean b = gotB.get(s.orderId());
            if (b == null) {
                unknown.add(s.orderId());
            } else if (b) {
                int n = Math.min(left, s.qty());
                kept += n;
                left -= n;
            } else {
                left -= another(s, byId.get(s.lotId()), others, Math.min(left, s.qty()));
            }
        }
        lots.saveAll(own);
        lots.saveAll(others);
        return new Settled(left, kept, unknown);
    }

    /** The customer has a unit that lay on the shelf before: its lot and this one change places. */
    private int another(Sale sale, StockLot from, List<StockLot> others, int units) {
        int left = units;
        for (StockLot o : others) {
            int n = Math.min(left, o.getQtyLeft());
            if (n > 0) {
                sales.move(sale, o.getId(), n);
                o.setQtyLeft(o.getQtyLeft() - n);
                from.setQtyLeft(from.getQtyLeft() + n);
                left -= n;
            }
        }
        return units - left;
    }

    /**
     * {@code units} on the shelf of one batch line are B from now on and belong to the batch line {@code to}; the counters of the cards
     * are moved with {@link #count}.
     *
     * @param to the same line when all its units are moved
     */
    public void move(long from, long to, Side b, int units) {
        List<StockLot> own = lots.findByBatchItemIdIn(List.of(from)).stream().sorted(Comparator.comparing(StockLot::getId).reversed()).toList();
        if (from == to) {
            own.forEach(l -> {
                l.setProductId(b.product().getId());
                l.setVariantId(b.variantId());
            });
            lots.saveAll(own);
            return;
        }
        int left = units;
        Long place = null;
        for (StockLot l : own) {
            int n = Math.min(left, l.getQtyLeft());
            if (n > 0) {
                l.setQtyLeft(l.getQtyLeft() - n);
                l.setQtyIn(l.getQtyIn() - n);
                place = l.place();
                left -= n;
            }
        }
        lots.saveAll(own);
        lots.deleteAll(own.stream().filter(l -> l.getQtyIn() <= 0).toList());
        StockLot part = new StockLot();
        part.setKind(StockLot.Kind.BATCH.name());
        part.setProductId(b.product().getId());
        part.setVariantId(b.variantId());
        part.setBatchItemId(to);
        part.setReceiptUnitId(to);
        part.setFifoOriginId(place);
        part.setQtyIn(units);
        part.setQtyLeft(units);
        lots.save(part);
    }

    public void count(Side a, Side b, int units) {
        Stock.overwrite(a.product(), a.variant(), a.stock() - units);
        Stock.overwrite(b.product(), b.variant(), b.stock() + units);
    }
}
