package com.maxsolch.shop.procurement.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** What another cost of a batch does to its goods already sold. The orders and the profit belong to the finance module. */
public interface SaleImpact {

    /**
     * @param reserved      taken by orders that are not sales yet
     * @param profitBefore  of the units of this batch that were sold; null — the cost of some of them is not known
     */
    record Impact(int sold, int reserved, Long profitBefore, Long profitAfter) {
        public static final Impact NONE = new Impact(0, 0, 0L, 0L);
    }

    /** @param unitCosts the new cost of a unit, by receipt; a receipt that is not here has none */
    Impact of(long batchId, Map<Long, Long> unitCosts);

    /** Units of the batch in one order that is a sale. @param costMinor null — not known */
    record SupplyOrderSold(String orderId, int units, long revenueMinor, Long costMinor) {
        public Long profitMinor() {
            return costMinor == null ? null : (Long) (revenueMinor - costMinor);
        }
    }

    /** @param reserved taken by orders that are not sales yet */
    record SupplySoldNow(int reserved, List<SupplyOrderSold> orders) {
        /** Null — the cost of some of the units is not known. */
        public Long profitMinor() {
            return orders.stream().allMatch(o -> o.costMinor() != null) ? (Long) orders.stream().mapToLong(SupplyOrderSold::profitMinor).sum() : null;
        }
    }

    /** By the costs written now; what the caller has changed must be flushed. */
    SupplySoldNow now(long batchId);

    /** The same for units of any lots. */
    SupplySoldNow ofLots(Collection<Long> lotIds);
}
