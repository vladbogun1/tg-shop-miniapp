package com.maxsolch.shop.marketplace.domain;

/**
 * The marketplace price of a SKU. The marketplace keeps {@code commissionBp} of the sale price, so the price is raised
 * until what is left equals the site price plus the item's own extra: {@code site × (1 + extra) ÷ (1 − commission)},
 * rounded up to a whole hryvnia. A plain «+10 %» would not cover a 10 % commission taken from the higher price.
 */
public final class Markup {

    static final long BP = 10_000L;

    private Markup() {
    }

    /**
     * @param commissionBp the marketplace's cut of the sale price, basis points (1080 = 10.8 %), below 100 %
     * @param extraBp      what the shop wants on top of the site price after the cut, basis points (0 = the site price)
     */
    public static long price(long siteMinor, int commissionBp, int extraBp) {
        if (siteMinor <= 0) {
            return 0;
        }
        long raised = Math.ceilDiv(Math.multiplyExact(siteMinor, BP + extraBp), BP - commissionBp);
        return Math.ceilDiv(raised, 100L) * 100L;
    }
}
