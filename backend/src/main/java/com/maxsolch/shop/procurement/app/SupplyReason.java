package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.SupplyError;

/** Why a person takes something back: kept in the history, so it cannot be empty. */
final class SupplyReason {

    private static final int MAX = 500;

    private SupplyReason() {
    }

    static String required(String text) {
        String why = text == null ? "" : text.strip();
        if (why.isEmpty() || why.length() > MAX) {
            throw new DomainException.BadRequest(SupplyError.REASON_REQUIRED);
        }
        return why;
    }
}
