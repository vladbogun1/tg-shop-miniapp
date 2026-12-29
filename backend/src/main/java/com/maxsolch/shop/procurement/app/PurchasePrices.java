package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The purchase price on the receipts: the cost of the lots, and so of everything sold from them, is counted from it. */
@Component
class PurchasePrices {

    private final PreorderBatchItemRepository items;

    PurchasePrices(PreorderBatchItemRepository items) {
        this.items = items;
    }

    /** What has come of the lines; the plan of an old supply is not among it. */
    List<PreorderBatchItem> of(List<Long> lines) {
        return items.findBySupplyLineIdIn(lines).stream().filter(i -> i.getReceiptKind() != null && !i.plan()).toList();
    }

    /**
     * All units of the line cost the same from now on. What was paid on top for a replacement stays on top.
     *
     * @param line      still with the old sum
     * @param unitMinor in the currency of the batch
     */
    void set(SupplyLine line, List<PreorderBatchItem> receipts, long unitMinor) {
        receipts.forEach(i -> i.setUnitPriceFx(i.getReceiptKind() == PreorderBatchItem.Receipt.REPLACEMENT ? replacement(line, i, unitMinor) : (Long) unitMinor));
        items.saveAll(receipts);
    }

    /**
     * What was received on the old screen is kept in the currency it was bought in and its units have no numbers. Before anything may come
     * besides it, both are as they are now; what a unit costs stays the same to the kopeck.
     *
     * @param own all goods of the supply
     */
    void inHryvnias(PreorderBatch batch, List<SupplyLine> own, Instant now) {
        BigDecimal rate = BatchCost.rateOf(batch.getCurrency(), batch.getFxRate());
        if (rate == null || own.stream().anyMatch(l -> l.getNetUahMinor() == null)) {
            throw new DomainException.Conflict(SupplyError.SOURCE_MISSING);
        }
        Map<Long, List<PreorderBatchItem>> came = of(own.stream().map(SupplyLine::getId).toList()).stream()
                .sorted(Comparator.comparing(PreorderBatchItem::getId)).collect(Collectors.groupingBy(PreorderBatchItem::getSupplyLineId));
        came.values().forEach(PurchasePrices::number);
        own.stream().filter(l -> l.getQtyReceived() + l.getQtyReplaced() + l.getQtyClosed() > l.getQtyOrdered())
                .forEach(l -> l.grew(l.getQtyReceived() + l.getQtyReplaced() + l.getQtyClosed() - l.getQtyOrdered(), now));
        if (!"UAH".equals(batch.getCurrency())) {
            own.stream().filter(l -> came.containsKey(l.getId())).forEach(l -> {
                List<PreorderBatchItem> receipts = came.get(l.getId());
                receipts.forEach(i -> i.setUnitPriceFx(BatchCost.toUah(i.getUnitPriceFx(), rate)));
                l.repriced(l.getNetFxMinor(), Math.multiplyExact(receipts.getFirst().getUnitPriceFx(), (long) l.getQtyOrdered()), now);
            });
            batch.setCurrency("UAH");
            batch.setFxRate(BigDecimal.ONE);
        }
        came.values().forEach(items::saveAll);
    }

    /** Units that came on the old screen get their numbers.
     *
     * @param receipts of one line, in their order */
    static void number(List<PreorderBatchItem> receipts) {
        List<PreorderBatchItem> came = receipts.stream().filter(i -> i.getQtyArrived() != null && i.getQtyArrived() > 0).toList();
        if (came.stream().allMatch(i -> i.getUnitFrom() != null)) {
            return;
        }
        int no = 1;
        for (PreorderBatchItem i : came) {
            i.setUnitFrom(no);
            no += i.getQtyArrived();
        }
    }

    /** The last number of a unit of the line that has come; 0 — none has. */
    int last(SupplyLine line) {
        return of(List.of(line.getId())).stream().filter(i -> i.getUnitFrom() != null && i.getQtyArrived() != null && i.getQtyArrived() > 0)
                .mapToInt(i -> i.getUnitFrom() + i.getQtyArrived() - 1).max().orElse(0);
    }

    private static Long replacement(SupplyLine line, PreorderBatchItem i, long unitMinor) {
        if (i.getUnitFrom() == null) {
            return i.getUnitPriceFx();                               // all its units have become other goods
        }
        long base = ExactUnitCosts.groups(line.getNetUahMinor(), line.getQtyOrdered(), i.getUnitFrom(), i.getQtyArrived()).getFirst().unitMinor();
        long unit = i.getUnitPriceFx() - base + unitMinor;
        if (unit < 0) {
            throw new DomainException.Conflict(SupplyError.COST_BELOW_ZERO);
        }
        return unit;
    }
}
