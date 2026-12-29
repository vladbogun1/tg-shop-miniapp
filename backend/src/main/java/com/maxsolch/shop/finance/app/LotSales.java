package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.analytics.app.MetricsFactsLoader;
import com.maxsolch.shop.analytics.domain.MetricsFacts;
import com.maxsolch.shop.finance.domain.MarginRows.Alloc;
import com.maxsolch.shop.finance.domain.MarginRows.Bundle;
import com.maxsolch.shop.finance.domain.MarginRows.LineMoney;
import com.maxsolch.shop.finance.domain.MarginRows.OrderProfit;
import com.maxsolch.shop.finance.infra.MarginQueries;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.procurement.app.CostingService.CostBook;
import com.maxsolch.shop.procurement.app.CostingService.UnitCost;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Where the units of some stock lots went: to orders that are sales, and to orders that are not sales yet. */
@Component
class LotSales {

    /** Units of one lot in one order; {@code cost} null inside — not known. */
    record Sold(StockLot lot, String orderId, int qty, long revenueMinor, UnitCost cost, Instant at) {
    }

    /** Units of one lot off the shelf for an order that still awaits its online payment. */
    record Reserved(StockLot lot, int qty) {
    }

    record Gone(List<Sold> sold, List<Reserved> reserved) {
        static final Gone NONE = new Gone(List.of(), List.of());
    }

    private final MarginInputs inputs;
    private final MarginQueries queries;
    private final MetricsFactsLoader facts;

    LotSales(MarginInputs inputs, MarginQueries queries, MetricsFactsLoader facts) {
        this.inputs = inputs;
        this.queries = queries;
        this.facts = facts;
    }

    /** @param book the costs of these lots */
    Gone of(Collection<StockLot> lots, CostBook book) {
        Map<Long, StockLot> lotById = lots.stream().collect(Collectors.toMap(StockLot::getId, Function.identity()));
        Map<String, Bundle> bundles = lotById.isEmpty() ? Map.of() : inputs.bundles(queries.orderIdsOfLots(lotById.keySet()));
        if (bundles.isEmpty()) {
            return Gone.NONE;
        }
        Set<String> soldIds = facts.load().orders().stream().filter(MetricsFacts.OrderFact::sold).map(MetricsFacts.OrderFact::id).collect(Collectors.toSet());
        Map<Long, StockLot> allLots = new HashMap<>(inputs.lotsById(bundles.values()));
        CostBook full = inputs.bookFor(bundles.values(), lots);
        List<Sold> sold = new ArrayList<>();
        List<Reserved> reserved = new ArrayList<>();
        for (Bundle b : bundles.values()) {
            if (!soldIds.contains(b.order().id())) {
                b.allocs().values().forEach(al -> al.stream().filter(a -> lotById.containsKey(a.lotId()))
                        .forEach(a -> reserved.add(new Reserved(lotById.get(a.lotId()), a.qty()))));
                continue;
            }
            OrderProfit m = MarginMath.compute(b, id -> full.of(allLots.get(id)), inputs.feePercent());
            for (LineMoney l : m.lines()) {
                int out = Math.max(1, l.item().unitsOut());
                for (Alloc a : l.allocs()) {
                    StockLot lot = lotById.get(a.lotId());
                    if (lot != null) {
                        sold.add(new Sold(lot, b.order().id(), a.qty(), l.revenue() * a.qty() / out, book.of(lot), a.at()));
                    }
                }
            }
        }
        return new Gone(sold, reserved);
    }
}
