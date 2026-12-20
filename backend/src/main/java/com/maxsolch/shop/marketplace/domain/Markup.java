package com.maxsolch.shop.marketplace.domain;

/** The marketplace price of a SKU: the site price plus the account's markup, rounded up to a whole hryvnia. */
public final class Markup {

    private Markup() {
    }

    /** @param markupBp basis points: 1000 = +10 % */
    public static long price(long siteMinor, int markupBp) {
        if (siteMinor <= 0) {
            return 0;
        }
        long raised = Math.ceilDiv(Math.multiplyExact(siteMinor, 10_000L + markupBp), 10_000L);
        return Math.ceilDiv(raised, 100L) * 100L;
    }
}
