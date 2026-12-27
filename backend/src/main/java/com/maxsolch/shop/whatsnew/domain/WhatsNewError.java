package com.maxsolch.shop.whatsnew.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code whatsnew} module's errors; the text of each is {@code error.whatsNew.<NAME>}. */
public enum WhatsNewError implements ErrorCode {

    VERSION_INVALID,
    /** {0} — which field is missing or too long. */
    NOTE_INVALID;

    @Override
    public String code() {
        return null;
    }
}
