package com.maxsolch.shop.order.app;

import com.maxsolch.shop.inventory.domain.SoldLots;
import com.maxsolch.shop.order.infra.OrderItemRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Order side of the {@link SoldLots} port: the lots the lines of the orders were taken from. */
@Component
class OrderSoldLots implements SoldLots {

    private final OrderItemRepository items;

    private final OrderRepository orders;

    OrderSoldLots(OrderItemRepository items, OrderRepository orders) {
        this.items = items;
        this.orders = orders;
    }

    @Override
    public boolean sold(Collection<Long> lotIds) {
        return !lotIds.isEmpty() && items.takenFromLots(lotIds) > 0;
    }

    @Override
    public List<Sale> salesOf(Collection<Long> lotIds) {
        return lotIds.isEmpty() ? List.of() : items.allocationsOf(lotIds).stream()
                .map(a -> new Sale(a.getItem().getId(), UuidUtil.toUuid(a.getItem().getOrder().getId()), a.getLotId(), a.getQty())).toList();
    }

    @Override
    public void hold(Collection<UUID> orderIds) {
        orderIds.stream().distinct().sorted(Comparator.comparing(UUID::toString)).forEach(id -> orders.findByIdForUpdate(UuidUtil.toBytes(id)));
    }

    @Override
    public void move(Sale sale, long toLot, int qty) {
        items.findById(sale.itemId()).orElseThrow().moveLot(sale.lotId(), toLot, qty);
    }
}
