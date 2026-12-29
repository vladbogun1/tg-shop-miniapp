package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.app.BatchMarginService.Detailed;
import com.maxsolch.shop.finance.app.BatchMarginService.Sold;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesDto;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesLineDto;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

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

    @Override
    public SupplySoldNow now(long batchId) {
        Detailed d = margin.detailed(batchId);
        return new SupplySoldNow(d.totals().reserved(), d.sales().stream().collect(Collectors.groupingBy(Sold::orderId, TreeMap::new, Collectors.toList()))
                .entrySet().stream().map(e -> order(e.getKey(), e.getValue())).toList());
    }

    private static SupplyOrderSold order(String id, List<Sold> units) {
        boolean known = units.stream().allMatch(s -> s.cost().minor() != null);
        return new SupplyOrderSold(id, units.stream().mapToInt(Sold::qty).sum(), units.stream().mapToLong(Sold::revenueMinor).sum(),
                known ? (Long) units.stream().mapToLong(s -> s.cost().minor() * s.qty()).sum() : null);
    }
}
