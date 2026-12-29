package com.maxsolch.shop.procurement.domain;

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
}
