package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.procurement.app.CostingService.CostBook;
import com.maxsolch.shop.procurement.domain.BatchCost;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** What a unit of a product was last bought for. A price that was itself taken over from another lot, or a gift, says nothing about it. */
@Component
class LastKnownCost {

    /** @param extra the delivery inside {@code unit}; null — not told apart */
    record Known(long unit, Long extra) {
    }

    private final LotLedger ledger;
    private final CostingService costing;

    LastKnownCost(LotLedger ledger, CostingService costing) {
        this.ledger = ledger;
        this.costing = costing;
    }

    /** @param variantId null — a product without variants */
    Optional<Known> of(byte[] productId, byte[] variantId) {
        List<StockLot> lots = ledger.lotsOfLine(productId, variantId).stream().filter(l -> l.getQtyIn() > 0 && !l.isCostGuessed())
                .sorted(Comparator.comparing(StockLot::place).thenComparing(StockLot::getId).reversed()).toList();
        CostBook book = costing.book(lots);
        return lots.stream().map(l -> known(l, book)).flatMap(Optional::stream).findFirst();
    }

    private static Optional<Known> known(StockLot lot, CostBook book) {
        Long unit = book.of(lot).minor();
        if (unit == null || unit <= 0) {
            return Optional.empty();
        }
        BatchCost.LineCost line = book.lineCostOf(lot);
        return Optional.of(new Known(unit, line == null ? lot.getUnitExtraMinor() : Long.valueOf(line.extraUnitMinor())));
    }
}
