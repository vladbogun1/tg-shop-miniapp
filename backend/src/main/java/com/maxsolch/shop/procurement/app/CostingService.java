package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the units of the batches cost (§5А.1): purchase price, rate and the share of the expenses, per stock lot (a {@link CostBook}).
 * The product's lots are {@link StockLotCosting}; the money is typed in the supply ({@link SupplyCosts}). Callers check the
 * «Финансы» right; nothing here reaches the public API.
 */
@Service
public class CostingService {

    private final PreorderBatchRepository batches;
    private final PreorderBatchItemRepository items;
    private final BatchExpenseRepository expenses;

    public CostingService(PreorderBatchRepository batches, PreorderBatchItemRepository items,
                          BatchExpenseRepository expenses) {
        this.batches = batches;
        this.items = items;
        this.expenses = expenses;
    }

    /** The cost of a unit of a lot; {@code minor} null = unknown. */
    public record UnitCost(Long minor, boolean preliminary) {
        static final UnitCost UNKNOWN = new UnitCost(null, false);
    }

    /** Unit costs of lots, computed once per request from the batches they came from. */
    public final class CostBook {
        private final Map<Long, UnitCost> byBatchItem = new HashMap<>();
        private final Map<Long, PreorderBatchItem> batchItems = new HashMap<>();
        private final Map<Long, PreorderBatch> batchById = new HashMap<>();
        private final Map<Long, BatchCost.LineCost> lineCosts = new HashMap<>();

        public UnitCost of(StockLot lot) {
            if (lot == null) {
                return UnitCost.UNKNOWN;
            }
            if (lot.batch()) {
                return byBatchItem.getOrDefault(lot.getBatchItemId(), UnitCost.UNKNOWN);
            }
            return new UnitCost(lot.getUnitCostMinor(), lot.isCostGuessed());
        }

        public PreorderBatch batchOf(StockLot lot) {
            PreorderBatchItem i = itemOf(lot);
            return i == null ? null : batchById.get(i.getBatchId());
        }

        /** The batch line a BATCH lot came from (purchase price in the batch currency); null otherwise. */
        public PreorderBatchItem itemOf(StockLot lot) {
            return lot == null || lot.getBatchItemId() == null ? null : batchItems.get(lot.getBatchItemId());
        }

        /** Purchase and expenses per unit of a BATCH lot's line; null otherwise. */
        public BatchCost.LineCost lineCostOf(StockLot lot) {
            return lot == null || lot.getBatchItemId() == null ? null : lineCosts.get(lot.getBatchItemId());
        }
    }

    /** Unit costs of the lots and of every other line of their batches. */
    @Transactional(readOnly = true)
    public CostBook book(Collection<StockLot> forLots) {
        Set<Long> itemIds = forLots.stream().map(StockLot::getBatchItemId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        CostBook book = new CostBook();
        if (itemIds.isEmpty()) {
            return book;
        }
        Set<Long> batchIds = items.findAllById(itemIds).stream().map(PreorderBatchItem::getBatchId)
                .collect(Collectors.toSet());
        for (PreorderBatch b : batches.findAllById(batchIds)) {
            List<PreorderBatchItem> lines = linesOf(b.getId());
            BatchCost.Result r = compute(b, lines);
            Map<Long, BatchCost.LineCost> costs = r.byLine();
            boolean preliminary = !b.isCostsFinal() || !r.problems().isEmpty();
            book.batchById.put(b.getId(), b);
            for (PreorderBatchItem i : lines) {
                book.batchItems.put(i.getId(), i);
                BatchCost.LineCost c = costs.get(i.getId());
                if (c != null) {
                    book.lineCosts.put(i.getId(), c);
                }
                book.byBatchItem.put(i.getId(), new UnitCost(c == null ? null : c.costUnitMinor(), preliminary));
            }
        }
        return book;
    }

    BatchCost.Result compute(PreorderBatch b, List<PreorderBatchItem> lines) {
        return compute(b, lines, expenses.findByBatchIdOrderByIdAsc(b.getId()));
    }

    static BatchCost.Result compute(PreorderBatch b, List<PreorderBatchItem> lines, List<BatchExpense> ex) {
        return BatchCost.compute(b.getCurrency(), b.getFxRate(), allocation(b.getCostAllocation()),
                lines.stream().map(i -> new BatchCost.Line(i.getId(), qtyOf(i), i.getUnitPriceFx(), i.getWeightG(),
                        i.getManualExtraMinor())).toList(),
                ex.stream().map(e -> new BatchCost.Expense(e.getBatchItemId(), e.getAmountMinor(), e.getCurrency(),
                        e.getFxRate())).toList());
    }

    /** Arrived units once the batch came, the ordered ones before (a forecast of the cost). */
    static int qtyOf(PreorderBatchItem i) {
        return i.getQtyArrived() != null ? i.getQtyArrived() : i.getQtyOrdered();
    }

    // ---------------------------------------------------------------- helpers

    /** The lines that cost money: a plan whose goods arrive as receipts of their own would count them twice. */
    private List<PreorderBatchItem> linesOf(long batchId) {
        return items.findByBatchIdOrderByIdAsc(batchId).stream().filter(i -> !i.plan()).toList();
    }

    static BatchCost.Allocation allocation(String s) {
        try {
            return s == null ? BatchCost.Allocation.BY_VALUE
                    : BatchCost.Allocation.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new DomainException.BadRequest(ProcurementError.BAD_ALLOCATION);
        }
    }

    public static Double pct(long part, long whole) {
        return whole == 0 ? null : Math.round(part * 1000.0 / whole) / 10.0;
    }
}
