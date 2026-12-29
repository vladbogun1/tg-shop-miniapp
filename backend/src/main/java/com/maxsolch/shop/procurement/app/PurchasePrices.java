package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import org.springframework.stereotype.Component;

import java.util.List;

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

    private static Long replacement(SupplyLine line, PreorderBatchItem i, long unitMinor) {
        long base = ExactUnitCosts.groups(line.getNetUahMinor(), line.getQtyOrdered(), i.getUnitFrom(), i.getQtyArrived()).getFirst().unitMinor();
        long unit = i.getUnitPriceFx() - base + unitMinor;
        if (unit < 0) {
            throw new DomainException.Conflict(SupplyError.COST_BELOW_ZERO);
        }
        return unit;
    }
}
