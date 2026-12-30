package com.maxsolch.shop.recap.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code recap} module's errors; the text of each is {@code error.recap.<NAME>}. */
public enum RecapError implements ErrorCode {

    NOT_FOUND,
    /** The page is empty, too big, or the year is out of range. */
    PAGE_INVALID,
    STORAGE_DOWN;

    @Override
    public String code() {
        return null;
    }
}
