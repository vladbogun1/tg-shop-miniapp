package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code procurement} module's errors; the text of each is {@code error.procurement.<NAME>} in the i18n bundles. */
public enum ProcurementError implements ErrorCode {

    BAD_PRICE("BAD_PRICE"),
    BAD_AMOUNT("BAD_AMOUNT"),
    AMOUNT_TOO_BIG("BAD_AMOUNT"),
    PRICE_TOO_BIG("BAD_PRICE"),
    PRODUCT_NOT_FOUND,
    BAD_ALLOCATION("BAD_ALLOCATION"),
    BAD_RATE("BAD_RATE"),
    BAD_VARIANT("BAD_VARIANT"),
    VARIANT_REQUIRED("VARIANT_REQUIRED"),
    PRODUCT_ID_REQUIRED,
    INVALID_ID,
    NBU_UNAVAILABLE("NBU_UNAVAILABLE");

    private final String code;

    ProcurementError() {
        this(null);
    }

    ProcurementError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
