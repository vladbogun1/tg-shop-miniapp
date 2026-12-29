package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesDto;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesLineDto;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Finance side of the {@link SaleImpact} port, by the same rules as the money of the batch. */
@Component
class SupplyFinancialImpact implements SaleImpact {

    private final BatchMarginService margin;

    SupplyFinancialImpact(BatchMarginService margin) {
        this.margin = margin;
    }

    @Override
    public Impact of(long batchId, Map<Long, Long> unitCosts) {
        BatchSalesDto now = margin.batch(batchId);
        List<BatchSalesLineDto> sold = now.lines().stream().filter(l -> l.sold() > 0).toList();
        boolean before = sold.stream().allMatch(l -> l.costUnitMinor() != null);
        boolean after = sold.stream().allMatch(l -> unitCosts.get(l.itemId()) != null);
        return new Impact(now.sold(), now.reserved(), before ? (Long) sold.stream().mapToLong(BatchSalesLineDto::profitMinor).sum() : null,
                after ? (Long) sold.stream().mapToLong(l -> l.revenueMinor() - unitCosts.get(l.itemId()) * l.sold()).sum() : null);
    }
}
