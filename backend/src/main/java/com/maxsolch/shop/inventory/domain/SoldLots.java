package com.maxsolch.shop.inventory.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Whether units of a lot are in somebody's order. Inventory asks before a receipt is taken back; whoever keeps the
 * {@link LotAllocations} answers (orders sit above inventory). Runs inside the caller's transaction with the product row locked.
 */
public interface SoldLots {

    boolean sold(Collection<Long> lotIds);

    /** Units of a lot in one line of an order. */
    record Sale(long itemId, UUID orderId, long lotId, int qty) {
    }

    /** Oldest first. */
    List<Sale> salesOf(Collection<Long> lotIds);

    /** Nobody changes these orders until the end of the transaction. Before the products, like everywhere orders are changed. */
    void hold(Collection<UUID> orderIds);

    /** {@code qty} units of the sale came from another lot of the same goods. The order stays as it is, only their cost is another one. */
    void move(Sale sale, long toLot, int qty);
}
