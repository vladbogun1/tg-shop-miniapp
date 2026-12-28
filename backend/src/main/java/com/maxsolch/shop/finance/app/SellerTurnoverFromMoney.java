package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.infra.SellerTurnoverQueries;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.seller.app.SellerTurnover;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** {@link SellerTurnover} counted from the money journal of the orders: the year is the shop's, not UTC's. */
@Component
class SellerTurnoverFromMoney implements SellerTurnover {

    private final SellerTurnoverQueries queries;
    private final ShopZone zone;

    SellerTurnoverFromMoney(SellerTurnoverQueries queries, ShopZone zone) {
        this.queries = queries;
        this.zone = zone;
    }

    @Override
    public Map<String, Money> of(int year) {
        Map<String, Money> out = new HashMap<>();
        queries.between(LocalDate.of(year, 1, 1).atStartOfDay(zone.zone()).toInstant(),
                LocalDate.of(year + 1, 1, 1).atStartOfDay(zone.zone()).toInstant())
                .forEach((id, r) -> out.put(id, new Money(r.receivedMinor(), r.expectedMinor(), r.toShip())));
        return out;
    }
}
