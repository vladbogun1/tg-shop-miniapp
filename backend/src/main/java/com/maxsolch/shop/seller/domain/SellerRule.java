package com.maxsolch.shop.seller.domain;

/** How a new order gets its seller. */
public enum SellerRule {
    /** Always the main one. */
    FIXED,
    /** The one furthest behind its share of the year's turnover, while the order fits its limit. */
    TURNOVER
}
