package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.CostSheet.Good;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Expense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** What the expenses of a supply lie on: everything that has come and everything still expected. Reads only. */
@Component
class ExpenseBasis {

    /**
     * @param goods   first the receipts in their order, then what is still coming
     * @param spreads of the expenses, in the same order
     */
    record Basis(PreorderBatch batch, List<PreorderBatchItem> receipts, List<Good> goods, List<BatchExpense> expenses, List<Spread> spreads) {

        List<Portion> parts() {
            return goods.stream().map(Good::portion).toList();
        }

        /** The expenses whose rate is known. */
        List<Expense> known() {
            return IntStream.range(0, expenses.size()).filter(i -> uah(expenses.get(i)) != null)
                    .mapToObj(i -> new Expense(uah(expenses.get(i)), spreads.get(i))).toList();
        }
    }

    private final PreorderBatchRepository batches;
    private final BatchExpenseRepository expenses;
    private final PreorderBatchItemRepository items;
    private final SupplyJson json;

    ExpenseBasis(PreorderBatchRepository batches, BatchExpenseRepository expenses, PreorderBatchItemRepository items, SupplyJson json) {
        this.batches = batches;
        this.expenses = expenses;
        this.items = items;
        this.json = json;
    }

    /** @param lines of the supply, as they are now */
    Basis of(long batchId, List<SupplyLine> lines) {
        PreorderBatch b = batches.findById(batchId).orElseThrow();
        List<PreorderBatchItem> all = items.findByBatchIdOrderByIdAsc(batchId);
        List<PreorderBatchItem> receipts = all.stream().filter(i -> i.getReceiptKind() != null && !i.plan() && i.getQtyArrived() != null).toList();
        List<SupplyLine> coming = lines.stream().filter(l -> l.waiting() > 0).sorted(Comparator.comparing(SupplyLine::getId)).toList();
        Map<Long, Long> documents = lines.stream().collect(Collectors.toMap(SupplyLine::getId, SupplyLine::getDocumentId));
        BigDecimal rate = BatchCost.rateOf(b.getCurrency(), b.getFxRate());
        List<Good> goods = new ArrayList<>();
        receipts.forEach(i -> goods.add(new Good(new Portion(i.getSupplyLineId(), documents.get(i.getSupplyLineId()), i.getId(), i.getQtyArrived(),
                i.getUnitPriceFx() == null || rate == null ? 0 : BatchCost.toUah(i.getUnitPriceFx() * i.getQtyArrived(), rate), i.getWeightG()),
                i.getUnitPriceFx() != null && rate != null, i.getReceiptKind() == PreorderBatchItem.Receipt.DAMAGED)));
        coming.forEach(l -> goods.add(new Good(new Portion(l.getId(), l.getDocumentId(), null, l.waiting(), expectedValue(l), l.getWeightG()),
                l.getNetUahMinor() != null, false)));
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(batchId);
        return new Basis(b, receipts, goods, own, spreads(b, all, own));
    }

    /** null — the rate is not known. */
    static Long uah(BatchExpense e) {
        BigDecimal rate = BatchCost.rateOf(e.getCurrency(), e.getFxRate());
        return rate == null ? null : BatchCost.toUah(e.getAmountMinor(), rate);
    }

    /** An expense of the old screen is spread as its batch was: by one method for all, or on the one line it was entered for. */
    List<Spread> spreads(PreorderBatch b, List<PreorderBatchItem> all, List<BatchExpense> own) {
        List<PreorderBatchItem> old = all.stream().filter(i -> i.getSupplyLineId() != null
                && (i.getReceiptKind() == null || i.getReceiptKind() == PreorderBatchItem.Receipt.LEGACY)).toList();
        Allocation method = old.isEmpty() ? Allocation.BY_VALUE : CostingService.allocation(b.getCostAllocation());
        Map<Long, Long> lineOf = old.stream().collect(Collectors.toMap(PreorderBatchItem::getId, PreorderBatchItem::getSupplyLineId));
        Map<Long, Long> typed = new HashMap<>();
        if (method == Allocation.MANUAL) {
            old.stream().filter(i -> i.getManualExtraMinor() != null).forEach(i -> typed.merge(i.getSupplyLineId(), i.getManualExtraMinor(), Long::sum));
        }
        return own.stream().map(e -> {
            if (e.getAllocationData() != null) {
                return json.read(e.getAllocationData(), Spread.class);
            }
            Long line = lineOf.get(e.getBatchItemId());
            return line == null ? Spread.of(method, Set.of(), typed) : Spread.of(Allocation.BY_QTY, Set.of(line), Map.of());
        }).toList();
    }

    private static long expectedValue(SupplyLine l) {
        return l.getNetUahMinor() == null ? 0 : Money.quotient(Math.multiplyExact(l.getNetUahMinor(), (long) l.waiting()), l.getQtyOrdered());
    }
}
