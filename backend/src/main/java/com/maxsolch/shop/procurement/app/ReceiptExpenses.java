package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.ExpenseBasis.Basis;
import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.ExpenseShares;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyMerge.Paid;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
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
    private final SupplyRepository supplies;
    private final ExpenseBasis basis;
    private final SupplyJson json;

    ReceiptExpenses(BatchExpenseRepository expenses, PreorderBatchItemRepository items, SupplyRepository supplies, ExpenseBasis basis, SupplyJson json) {
        this.expenses = expenses;
        this.items = items;
        this.supplies = supplies;
        this.basis = basis;
        this.json = json;
    }

    /**
     * Costs that were closed are open again: what they were closed for has changed.
     *
     * @param lines of the supply, as they are now; the batch is locked
     */
    void spread(long batchId, List<SupplyLine> lines) {
        Basis x = basis.of(batchId, lines);
        if (x.batch().isCostsFinal()) {
            x.batch().setCostsFinal(false);
            supplies.findByBatchId(batchId).ifPresent(s -> s.costsClosed(false));
        }
        if (x.receipts().isEmpty()) {
            return;
        }
        keep(x.batch(), x.expenses(), x.spreads());
        Map<Long, Long> shares = ExpenseShares.of(x.known(), x.parts());
        x.receipts().forEach(i -> i.setManualExtraMinor(shares.get(i.getId())));
        items.saveAll(x.receipts());
    }

    /** From here on every expense carries its own way of being spread, and the batch only keeps the shares. */
    private void keep(PreorderBatch b, List<BatchExpense> own, List<Spread> spreads) {
        for (int i = 0; i < own.size(); i++) {
            own.get(i).setAllocationData(json.write(spreads.get(i)));
            own.get(i).setBatchItemId(null);
        }
        expenses.saveAll(own);
        b.setCostAllocation(Allocation.MANUAL.name());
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
        return x.whole() ? x.only(lines) : x;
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

    private Spread spreadOf(BatchExpense e) {
        return e.getAllocationData() == null ? Spread.BY_VALUE : json.read(e.getAllocationData(), Spread.class);
    }

    /**
     * A supply of the old screen gets its first box. Until now the version before could receive it by its own lines; from here on they
     * are only a memory of the plan, the goods come as receipts in hryvnias, and what an expense was paid for is kept with it.
     */
    void leaveThePlan(PreorderBatch batch) {
        List<PreorderBatchItem> all = items.findByBatchIdOrderByIdAsc(batch.getId());
        List<PreorderBatchItem> plan = all.stream().filter(i -> i.getReceiptKind() == null && i.getSupplyLineId() != null).toList();
        if (plan.isEmpty()) {
            return;
        }
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(batch.getId());
        keep(batch, own, basis.spreads(batch, all, own));
        plan.forEach(i -> {
            i.setReceiptKind(PreorderBatchItem.Receipt.LEGACY_PLAN);
            i.setQtyArrived(0);
        });
        items.saveAll(plan);
        batch.setCurrency("UAH");
        batch.setFxRate(BigDecimal.ONE);
    }
}
