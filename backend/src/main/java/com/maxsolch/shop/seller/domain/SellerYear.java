package com.maxsolch.shop.seller.domain;

import org.springframework.lang.Nullable;

/**
 * A seller's year.
 *
 * @param limitMinor       what it may turn over; null = not entered, nothing is checked
 * @param otherIncomeMinor its income outside the shop, counted against the limit
 */
public record SellerYear(@Nullable Long limitMinor, long otherIncomeMinor) {

    public static final SellerYear EMPTY = new SellerYear(null, 0);

    /** What is left of the limit; null = no limit. */
    @Nullable
    public Long leftMinor(long turnoverMinor, long expectedMinor) {
        return limitMinor == null ? null : limitMinor - otherIncomeMinor - turnoverMinor - expectedMinor;
    }
}
