package com.maxsolch.shop.payment.app;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/** Tax rate codes of the merchant's PRRO as the admin types them ("1" or "1,2"): one list for every receipt line. */
@Slf4j
final class FiscalTaxCodes {

    private FiscalTaxCodes() {
    }

    static List<Integer> parse(String raw) {
        List<Integer> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String part : raw.split("[,;\\s]+")) {
            if (!part.isBlank()) {
                try {
                    out.add(Integer.parseInt(part.trim()));
                } catch (NumberFormatException e) {
                    log.warn("payment.fiscalTaxCodes: '{}' is not a number — ignored", part);
                }
            }
        }
        return out;
    }
}
