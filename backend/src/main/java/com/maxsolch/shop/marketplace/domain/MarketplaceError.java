package com.maxsolch.shop.marketplace.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code marketplace} module's errors; the text of each is {@code error.marketplace.<NAME>} in the i18n bundles. */
public enum MarketplaceError implements ErrorCode {

    /** MARKETPLACE_MASTER_KEY is not set on this server: a password cannot be stored or read. */
    NO_MASTER_KEY,
    KEY_MISMATCH,
    /** Real calls to the marketplace are switched off on this server (demo, local copy of prod). */
    HTTP_DISABLED,
    NOT_CONNECTED,
    CREDENTIALS_REQUIRED,
    LOGIN_REJECTED,
    /** The token is no longer accepted: the caller logs in again once (never shown when that works). */
    TOKEN_EXPIRED,
    UNAVAILABLE,
    /** The new login opens another store than the linked items belong to. */
    OTHER_MARKET,
    BAD_MARKUP,
    BAD_COMMISSION,
    LISTING_NOT_FOUND,
    PRODUCT_NOT_FOUND,
    VARIANT_REQUIRED,
    ITEM_ALREADY_LINKED,
    SKU_ALREADY_LINKED;

    private final String code;

    MarketplaceError() {
        this(null);
    }

    MarketplaceError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
