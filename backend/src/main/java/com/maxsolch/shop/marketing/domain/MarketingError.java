package com.maxsolch.shop.marketing.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code marketing} module's errors; the text of each is {@code error.marketing.<NAME>}. */
public enum MarketingError implements ErrorCode {

    LINK_NOT_FOUND,
    NAME_REQUIRED,
    TARGET_NOT_FOUND,
    SYSTEM_LINK,
    SPEND_INVALID,
    SPEND_DATE_INVALID,
    RATE_REQUIRED;

    @Override
    public String code() {
        return null;
    }
}
