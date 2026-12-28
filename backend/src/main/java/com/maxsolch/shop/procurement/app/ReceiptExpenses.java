package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.ExpenseShares;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Expense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyMerge.Paid;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.platform.util.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The expenses of a supply on its receipts. The one place that writes the shares: after a receiving, after it is taken back, after
 * the rest is given up, after an expense changes.
 */
@Component
class ReceiptExpenses {

    private final BatchExpenseRepository expenses;
    private final PreorderBatchItemRepository items;
    private final SupplyJson json;

    ReceiptExpenses(BatchExpenseRepository expenses, PreorderBatchItemRepository items, SupplyJson json) {
        this.expenses = expenses;
        this.items = items;
        this.json = json;
    }

    /** @param lines of the supply, as they are now; the batch is locked */
    void spread(long batchId, List<SupplyLine> lines) {
        List<PreorderBatchItem> receipts = items.findByBatchIdOrderByIdAsc(batchId).stream().filter(i -> !i.plan()).toList();
        List<Portion> parts = new ArrayList<>();
        receipts.forEach(i -> parts.add(new Portion(i.getSupplyLineId(), i.getId(), i.getQtyArrived(), i.getUnitPriceFx() * i.getQtyArrived(), i.getWeightG())));
        lines.stream().filter(l -> l.waiting() > 0).sorted(Comparator.comparing(SupplyLine::getId))
                .forEach(l -> parts.add(new Portion(l.getId(), null, l.waiting(), expectedValue(l), l.getWeightG())));
        List<Expense> all = new ArrayList<>();
        for (BatchExpense e : expenses.findByBatchIdOrderByIdAsc(batchId)) {
            BigDecimal rate = BatchCost.rateOf(e.getCurrency(), e.getFxRate());
            if (rate != null) {
                all.add(new Expense(BatchCost.toUah(e.getAmountMinor(), rate), spreadOf(e)));
            }
        }
        Map<Long, Long> shares = ExpenseShares.of(all, parts);
        receipts.forEach(i -> i.setManualExtraMinor(shares.get(i.getId())));
        items.saveAll(receipts);
    }

    /** An expense was paid for these very lines: they cannot be given to others behind its back. */
    boolean paidFor(long batchId, Set<Long> lineIds) {
        return expenses.findByBatchIdOrderByIdAsc(batchId).stream().map(this::spreadOf)
                .anyMatch(x -> x.lines().stream().anyMatch(lineIds::contains) || x.weights().keySet().stream().anyMatch(lineIds::contains));
    }

    /** What was paid for the whole supply was paid for {@code lines} only: others are about to come under it. @return every expense as it was */
    List<Paid> pin(long batchId, Set<Long> lines) {
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(batchId);
        List<Paid> before = own.stream().map(e -> new Paid(e.getId(), e.getAllocationData())).toList();
        own.forEach(e -> e.setAllocationData(json.write(pinned(spreadOf(e), lines))));
        expenses.saveAll(own);
        return before;
    }

    private static Spread pinned(Spread x, Set<Long> lines) {
        return x.lines().isEmpty() ? new Spread(x.schemaVersion(), x.method(), lines, x.weights()) : x;
    }

    void carry(long from, long to) {
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(from);
        own.forEach(e -> e.setBatchId(to));
        expenses.saveAll(own);
    }

    /** {@link #pin} and {@link #carry} back; false — somebody has changed the expenses since, nothing is written. */
    boolean putBack(long from, long to, List<Paid> paid, Set<Long> paidLines, List<Paid> kept, Set<Long> keptLines) {
        Map<Long, BatchExpense> now = new HashMap<>();
        expenses.findByBatchIdOrderByIdAsc(from).forEach(e -> now.put(e.getId(), e));
        boolean same = paid.stream().allMatch(p -> untouched(now.get(p.expense()), p, paidLines)) && kept.stream().allMatch(p -> untouched(now.get(p.expense()), p, keptLines));
        if (!same || now.size() != paid.size() + kept.size()) {
            return false;
        }
        paid.forEach(p -> now.get(p.expense()).setBatchId(to));
        java.util.stream.Stream.concat(paid.stream(), kept.stream()).forEach(p -> now.get(p.expense()).setAllocationData(p.before()));
        expenses.saveAll(now.values());
        return true;
    }

    private boolean untouched(BatchExpense e, Paid p, Set<Long> lines) {
        return e != null && spreadOf(e).equals(pinned(p.before() == null ? Spread.BY_VALUE : json.read(p.before(), Spread.class), lines));
    }

    private static long expectedValue(SupplyLine l) {
        return l.getNetUahMinor() == null ? 0 : Money.quotient(Math.multiplyExact(l.getNetUahMinor(), (long) l.waiting()), l.getQtyOrdered());
    }

    private Spread spreadOf(BatchExpense e) {
        return e.getAllocationData() == null ? Spread.BY_VALUE : json.read(e.getAllocationData(), Spread.class);
    }

    /**
     * A supply of the old screen gets its first box. Until now the version before could receive it by its own lines; from here on they
     * are only a memory of the plan, the goods come as receipts in hryvnias, and what an expense was paid for is kept with it.
     */
    void leaveThePlan(PreorderBatch batch) {
        List<PreorderBatchItem> plan = items.findByBatchIdOrderByIdAsc(batch.getId()).stream()
                .filter(i -> i.getReceiptKind() == null && i.getSupplyLineId() != null).toList();
        if (plan.isEmpty()) {
            return;
        }
        BatchCost.Allocation method = CostingService.allocation(batch.getCostAllocation());
        Map<Long, Long> lineOf = new HashMap<>();
        Map<Long, Long> typed = new HashMap<>();
        for (PreorderBatchItem i : plan) {
            lineOf.put(i.getId(), i.getSupplyLineId());
            if (method == BatchCost.Allocation.MANUAL && i.getManualExtraMinor() != null) {
                typed.merge(i.getSupplyLineId(), i.getManualExtraMinor(), Long::sum);
            }
            i.setReceiptKind(PreorderBatchItem.Receipt.LEGACY_PLAN);
            i.setQtyArrived(0);
        }
        items.saveAll(plan);
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(batch.getId());
        for (BatchExpense e : own) {
            Long line = lineOf.get(e.getBatchItemId());
            e.setAllocationData(json.write(line == null ? new Spread(1, method, Set.of(), typed)
                    : new Spread(1, BatchCost.Allocation.BY_QTY, Set.of(line), Map.of())));
            e.setBatchItemId(null);
        }
        expenses.saveAll(own);
        batch.setCurrency("UAH");
        batch.setFxRate(BigDecimal.ONE);
        batch.setCostAllocation(BatchCost.Allocation.MANUAL.name());
    }
}
