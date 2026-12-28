package com.maxsolch.shop.inventory.domain;

import java.util.Collection;

/**
 * Whether units of a lot are in somebody's order. Inventory asks before a receipt is taken back; whoever keeps the
 * {@link LotAllocations} answers (orders sit above inventory). Runs inside the caller's transaction with the product row locked.
 */
public interface SoldLots {

    boolean sold(Collection<Long> lotIds);
}
