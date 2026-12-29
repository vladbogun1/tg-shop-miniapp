package com.maxsolch.shop.seller.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code seller} module's errors; the text of each is {@code error.seller.<NAME>}. */
public enum SellerError implements ErrorCode {

    UNKNOWN,
    /** Orders or a cashier of its own keep it. */
    IN_USE,
    SHARE_INVALID,
    AMOUNT_INVALID,
    /** {0} — the names with a share, or nothing. */
    TURNOVER_NEEDS_TWO,
    /** {0} — the seller, {1} — what it lacks. */
    TURNOVER_NOT_READY;

    @Override
    public String code() {
        return null;
    }
}
