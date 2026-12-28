package com.maxsolch.shop.order.app;

import com.maxsolch.shop.inventory.domain.SoldLots;
import com.maxsolch.shop.order.infra.OrderItemRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;

/** Order side of the {@link SoldLots} port: the lots the lines of the orders were taken from. */
@Component
class OrderSoldLots implements SoldLots {

    private final OrderItemRepository items;

    OrderSoldLots(OrderItemRepository items) {
        this.items = items;
    }

    @Override
    public boolean sold(Collection<Long> lotIds) {
        return !lotIds.isEmpty() && items.takenFromLots(lotIds) > 0;
    }
}
