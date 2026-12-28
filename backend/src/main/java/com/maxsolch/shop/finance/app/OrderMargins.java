package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.domain.MarginRows.Bundle;
import com.maxsolch.shop.finance.domain.MarginRows.OrderProfit;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.procurement.app.CostingService.CostBook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Profit of a set of orders at once, by the same math as {@link MarginService} (the ads report sums it per ad). */
@Service
public class OrderMargins {

    private final MarginInputs inputs;

    OrderMargins(MarginInputs inputs) {
        this.inputs = inputs;
    }

    /** Order id -> its profit; an unknown id is absent. */
    @Transactional(readOnly = true)
    public Map<String, OrderProfit> of(Collection<String> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Bundle> bundles = inputs.bundles(orderIds);
        CostBook book = inputs.bookFor(bundles.values(), List.of());
        Map<Long, StockLot> lots = inputs.lotsById(bundles.values());
        return bundles.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                e -> MarginMath.compute(e.getValue(), id -> book.of(lots.get(id)), inputs.feePercent())));
    }
}
