package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.domain.FinanceError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.BatchCatalog;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesDto;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesLineDto;
import com.maxsolch.shop.procurement.app.CostingService;
import com.maxsolch.shop.procurement.app.CostingService.CostBook;
import com.maxsolch.shop.procurement.app.CostingService.UnitCost;
import com.maxsolch.shop.procurement.app.LineProducts;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * P&amp;L of one purchase batch (§5А.3): what was spent, what its units sold for and cost, what is left on the shelf.
 * Where the units of its lots went is {@link LotSales}.
 */
@Service
public class BatchMarginService {

    private final LotSales lotSales;
    private final CostingService costing;
    private final LotLedger ledger;
    private final BatchCatalog batches;
    private final LineProducts queue;

    BatchMarginService(LotSales lotSales, CostingService costing, LotLedger ledger, BatchCatalog batches, LineProducts queue) {
        this.lotSales = lotSales;
        this.costing = costing;
        this.ledger = ledger;
        this.batches = batches;
        this.queue = queue;
    }

    /** The money of a batch and every sale of its units, the last one first. */
    public record Detailed(BatchSalesDto totals, List<Sold> sales) {
    }

    /** Units of one line of a batch in one order; {@code cost} null — not known. */
    public record Sold(long itemId, String orderId, int qty, long revenueMinor, UnitCost cost, Instant at) {
    }

    @Transactional(readOnly = true)
    public BatchSalesDto batch(long batchId) {
        return detailed(batchId).totals();
    }

    @Transactional(readOnly = true)
    public Detailed detailed(long batchId) {
        PreorderBatch pb = batches.find(batchId).orElseThrow(() -> new DomainException.NotFound(FinanceError.BATCH_NOT_FOUND));
        List<PreorderBatchItem> lines = batches.receiptsOf(batchId);
        List<StockLot> batchLots = ledger.lotsOfBatchItems(lines.stream().map(PreorderBatchItem::getId).toList());
        CostBook book = costing.book(batchLots);
        Sales sales = salesByLine(batchLots, book);
        return new Detailed(summary(batchId, pb, lines, batchLots, book, sales),
                sales.all().stream().sorted(Comparator.comparing(Sold::at, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Sold::orderId).thenComparing(Sold::itemId)).toList());
    }

    /** Per batch line {sold, revenue, cost, reserved}, and when the last of its units left. */
    private record Sales(Map<Long, long[]> perLine, Instant last, List<Sold> all) {
    }

    private Sales salesByLine(List<StockLot> batchLots, CostBook book) {
        LotSales.Gone gone = lotSales.of(batchLots, book);
        Map<Long, long[]> perLine = new HashMap<>(); // itemId → {sold, revenue, cost, reserved}
        // awaiting online payment: off the shelf, but not a sale yet
        gone.reserved().forEach(r -> perLine.computeIfAbsent(r.lot().getBatchItemId(), k -> new long[4])[3] += r.qty());
        Instant last = null;
        List<Sold> all = new ArrayList<>();
        for (LotSales.Sold x : gone.sold()) {
            all.add(new Sold(x.lot().getBatchItemId(), x.orderId(), x.qty(), x.revenueMinor(), x.cost(), x.at()));
            long[] line = perLine.computeIfAbsent(x.lot().getBatchItemId(), k -> new long[4]);
            line[0] += x.qty();
            line[1] += x.revenueMinor();
            line[2] += x.cost().minor() == null ? 0 : x.cost().minor() * x.qty();
            if (x.at() != null && (last == null || x.at().isAfter(last))) {
                last = x.at();
            }
        }
        return new Sales(perLine, last, all);
    }

    private BatchSalesDto summary(long batchId, PreorderBatch pb, List<PreorderBatchItem> lines,
                                  List<StockLot> batchLots, CostBook book, Sales sales) {
        Map<Long, long[]> perLine = sales.perLine();
        Instant last = sales.last();
        Map<String, Product> products = queue.productsOf(lines.stream().map(PreorderBatchItem::getProductId).toList());
        List<BatchSalesLineDto> out = new ArrayList<>();
        long spent = 0;
        long revenue = 0;
        long costSold = 0;
        long leftValue = 0;
        int arrived = 0;
        int sold = 0;
        int left = 0;
        int reserved = 0;
        boolean preliminary = false;
        for (PreorderBatchItem i : lines) {
            Product p = products.get(UuidUtil.toString(i.getProductId()));
            ProductVariant v = p == null ? null : p.variant(i.getVariantId());
            int in = i.getQtyArrived() == null ? 0 : i.getQtyArrived();
            int l = batchLots.stream().filter(x -> x.getBatchItemId().equals(i.getId()))
                    .mapToInt(StockLot::getQtyLeft).sum();
            UnitCost u = batchLots.stream().filter(x -> x.getBatchItemId().equals(i.getId())).findFirst()
                    .map(book::of).orElse(new UnitCost(null, false));
            long[] s = perLine.getOrDefault(i.getId(), new long[4]);
            long unit = u.minor() == null ? 0 : u.minor();
            spent += unit * in;
            revenue += s[1];
            costSold += s[2];
            leftValue += unit * l;
            arrived += in;
            sold += (int) s[0];
            left += l;
            reserved += (int) s[3];
            preliminary |= u.preliminary() || (u.minor() == null && in > 0);
            out.add(new BatchSalesLineDto(i.getId(), p == null ? "(товар удалён)" : p.getTitle(),
                    v == null ? null : v.getName(), in, (int) s[0], (int) s[3], l, u.minor(), s[1], s[2],
                    s[1] - s[2]));
        }
        // Another box is still to come: an empty shelf is not the end of the batch yet.
        Instant soldOut = arrived > 0 && left == 0 && reserved == 0 && !batches.partlyArrived(batchId) ? last : null;
        Integer days = soldOut != null && pb.getArrivedAt() != null
                ? (int) Math.max(0, Duration.between(pb.getArrivedAt(), soldOut).toDays()) : null;
        long profit = revenue - costSold;
        return new BatchSalesDto(batchId, spent, revenue, costSold, profit,
                revenue > 0 ? CostingService.pct(profit, revenue) : null, arrived, sold, reserved, left, leftValue,
                pb.getArrivedAt(), soldOut, days, preliminary, out);
    }
}
