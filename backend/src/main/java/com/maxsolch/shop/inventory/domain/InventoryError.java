package com.maxsolch.shop.inventory.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code inventory} module's errors; the text of each is {@code error.inventory.<NAME>} in the i18n bundles. */
public enum InventoryError implements ErrorCode {

    STOCK_REASON_REQUIRED("STOCK_REASON_REQUIRED"),
    STOCK_REASON_REQUIRED_OTHER("STOCK_REASON_REQUIRED"),
    OUT_OF_STOCK,
    PRODUCT_DELETED,
    WRITE_OFF_NOT_FOUND,
    /** A raise by hand without saying where the units came from (and, for a purchase, the cost). */
    STOCK_SOURCE_REQUIRED("STOCK_SOURCE_REQUIRED"),
    /** The dialog confirmed another count than the save adds (the stock moved meanwhile). */
    STOCK_SOURCE_MISMATCH("STOCK_SOURCE_MISMATCH"),
    /** Unknown source, a negative cost, or a batch line that is not an arrived line of this product. */
    BAD_STOCK_SOURCE("BAD_STOCK_SOURCE"),
    /** Fewer units are free than are to be taken: the others are kept for customers. */
    UNITS_HELD("UNITS_HELD"),
    BAD_UNITS("BAD_UNITS");

    private final String code;

    InventoryError() {
        this(null);
    }

    InventoryError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
