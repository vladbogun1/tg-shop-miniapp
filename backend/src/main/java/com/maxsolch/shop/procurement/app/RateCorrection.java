package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * «Не тот курс»: every line of the order costs what it did in its own currency by another rate, and so do the charges printed on the order.
 * A line whose price a person has typed in hryvnias is not of the paper any more and stays.
 */
@Component
class RateCorrection implements CorrectionStep {

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final BatchExpenseRepository expenses;
    private final PurchasePrices prices;
    private final SupplyJson json;

    RateCorrection(SupplyDocumentRepository documents, SupplyLineRepository lines, BatchExpenseRepository expenses, PurchasePrices prices, SupplyJson json) {
        this.documents = documents;
        this.lines = lines;
        this.expenses = expenses;
        this.prices = prices;
        this.json = json;
    }

    @Override
    public SupplyCorrectionKind kind() {
        return SupplyCorrectionKind.RATE;
    }

    @Override
    public Righted apply(Work w) {
        SupplyDocument d = document(w);
        BigDecimal rate = d.getCurrency() == null ? null : SupplyCostPlan.rate(d.getCurrency(), w.asked().rate());
        if (rate == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        if (d.getFxRate() != null && rate.compareTo(d.getFxRate()) == 0) {
            return null;
        }
        String was = d.getFxRate() == null ? null : d.getFxRate().stripTrailingZeros().toPlainString();
        List<SupplyLine> all = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(w.supply().getId()).stream()
                .filter(l -> l.getDocumentId() == d.getId() && l.getNetFxMinor() != null && l.getQtyOrdered() != null)
                .filter(l -> l.getState() == SupplyLine.State.ACTIVE || l.getState() == SupplyLine.State.SPLIT).toList();
        boolean kept = d.getCurrency().equals(w.batch().getCurrency());                    // received on the old screen: the receipts are in it
        if (kept) {
            w.batch().setFxRate(rate);
        }
        all.forEach(l -> reprice(l, rate, kept, w.now()));
        lines.saveAll(all);
        charges(w.batch().getId(), d, rate);
        d.rated(rate, w.now());
        documents.save(d);
        boolean away = all.stream().filter(l -> l.getState() == SupplyLine.State.SPLIT)
                .anyMatch(l -> lines.findByParentIdOrderById(l.getId()).stream().anyMatch(p -> p.getState() != SupplyLine.State.CANCELLED && p.getSupplyId() != l.getSupplyId()));
        return new Righted(d.getOrderNo(), null, was, rate.stripTrailingZeros().toPlainString(), away ? List.of("PARTS_ELSEWHERE") : List.of());
    }

    private SupplyDocument document(Work w) {
        return documents.findBySupplyIdOrderById(w.supply().getId()).stream()
                .filter(d -> String.valueOf(d.getId()).equals(w.asked().documentId()) && d.live()).findFirst()
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    /**
     * Units that have come cost the same whole number of kopecks each, so the sum of the line may be off by half a kopeck a unit: the lots
     * they were sold from are not divided for that. Until something has come the sum is exact.
     */
    private void reprice(SupplyLine l, BigDecimal rate, boolean kept, Instant now) {
        long net = BatchCost.toUah(l.getNetFxMinor(), rate);
        List<PreorderBatchItem> came = kept ? List.of() : prices.of(List.of(l.getId()));
        if (!came.isEmpty()) {
            long unit = Money.quotient(net, l.getQtyOrdered());
            prices.set(l, came, unit);
            net = Math.multiplyExact(unit, (long) l.getQtyOrdered());
        }
        l.repriced(l.getNetFxMinor(), net, now);
    }

    /** Known by what is printed: a person may have spread the charge over other lines than those of the order. */
    private void charges(long batchId, SupplyDocument d, BigDecimal rate) {
        List<byte[]> printed = d.getEvidence() == null ? List.of() : json.read(d.getEvidence(), OrderEvidence.class).amounts().stream()
                .map(a -> SupplyCharges.key(d.getId(), a.key())).toList();
        List<BatchExpense> own = expenses.findByBatchIdOrderByIdAsc(batchId).stream()
                .filter(e -> e.getSupplySourceKey() != null && d.getCurrency().equals(e.getCurrency()))
                .filter(e -> printed.stream().anyMatch(k -> Arrays.equals(k, e.getSupplySourceKey()))
                        || e.getAllocationData() != null && d.getId().equals(json.read(e.getAllocationData(), Spread.class).document())).toList();
        own.forEach(e -> e.setFxRate(rate));
        expenses.saveAll(own);
    }
}
