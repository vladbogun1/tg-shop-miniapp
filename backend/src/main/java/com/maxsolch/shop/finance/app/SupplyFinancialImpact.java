package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.app.BatchMarginService.Detailed;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesDto;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesLineDto;
import com.maxsolch.shop.procurement.app.CostingService;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Finance side of the {@link SaleImpact} port, by the same rules as the money of the batch. */
@Component
class SupplyFinancialImpact implements SaleImpact {

    private final BatchMarginService margin;
    private final LotSales sales;
    private final LotLedger ledger;
    private final CostingService costing;

    SupplyFinancialImpact(BatchMarginService margin, LotSales sales, LotLedger ledger, CostingService costing) {
        this.margin = margin;
        this.sales = sales;
        this.ledger = ledger;
        this.costing = costing;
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
        return now(d.totals().reserved(), d.sales().stream().map(s -> new SoldPart(s.orderId(), s.qty(), s.revenueMinor(), s.cost().minor())).toList());
    }

    @Override
    public SupplySoldNow ofLots(Collection<Long> lotIds) {
        List<StockLot> lots = ledger.lotsByIds(lotIds);
        LotSales.Gone gone = sales.of(lots, costing.book(lots));
        return now(gone.reserved().stream().mapToInt(LotSales.Reserved::qty).sum(),
                gone.sold().stream().map(s -> new SoldPart(s.orderId(), s.qty(), s.revenueMinor(), s.cost().minor())).toList());
    }

    /** @param unitMinor null — not known */
    private record SoldPart(String orderId, int qty, long revenueMinor, Long unitMinor) {
    }

    private static SupplySoldNow now(int reserved, List<SoldPart> sold) {
        return new SupplySoldNow(reserved, sold.stream().collect(Collectors.groupingBy(SoldPart::orderId, TreeMap::new, Collectors.toList()))
                .entrySet().stream().map(e -> order(e.getKey(), e.getValue())).toList());
    }

    private static SupplyOrderSold order(String id, List<SoldPart> units) {
        boolean known = units.stream().allMatch(s -> s.unitMinor() != null);
        return new SupplyOrderSold(id, units.stream().mapToInt(SoldPart::qty).sum(), units.stream().mapToLong(SoldPart::revenueMinor).sum(),
                known ? (Long) units.stream().mapToLong(s -> s.unitMinor() * s.qty()).sum() : null);
    }
}
