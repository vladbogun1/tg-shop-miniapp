package com.maxsolch.shop.marketing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** What one link cost on one day ({@code ad_spend}); no row = unknown, 0 = confirmed that nothing was spent. */
public record AdSpend(long linkId, LocalDate date, long amountMinor, String currency, long inputMinor,
                      BigDecimal fxRate) {

    public static final String UAH = "UAH";
    public static final String USD = "USD";

    /** Hryvnias are kept as typed; dollars are converted by the rate typed next to them. */
    public static AdSpend of(long linkId, LocalDate date, String currency, long inputMinor, BigDecimal rate) {
        if (UAH.equals(currency)) {
            return new AdSpend(linkId, date, inputMinor, UAH, inputMinor, null);
        }
        long uah = rate.multiply(BigDecimal.valueOf(inputMinor)).setScale(0, RoundingMode.HALF_UP).longValueExact();
        return new AdSpend(linkId, date, uah, USD, inputMinor, rate);
    }
}
