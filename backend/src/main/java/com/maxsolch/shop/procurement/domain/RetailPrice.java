package com.maxsolch.shop.procurement.domain;

/** The price the shop would ask by its rule: twice the purchase, in whole tens of hryvnias. Only offered, never set by itself. */
public final class RetailPrice {

    private static final long TEN = 1_000;

    private RetailPrice() {
    }

    /** @param unitUahMinor the purchase of one, kopecks */
    public static long suggested(long unitUahMinor) {
        return Math.max(TEN, Math.round(unitUahMinor * 2 / (double) TEN) * TEN);
    }
}
