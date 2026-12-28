package com.maxsolch.shop.procurement.domain.receiving;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The retail prices a person agreed to for the goods of a box ({@code supply_boxes.price_checks}). Goods get on the shelf only with a
 * check that still stands on what it was made on.
 */
public record PriceChecks(int schemaVersion, Map<String, AgreedPrice> goods) {

    public static final PriceChecks EMPTY = new PriceChecks(1, Map.of());

    /** KEEP — the price of the shop, SUGGESTED — by the purchase, MANUAL — typed. */
    public enum Way { KEEP, SUGGESTED, MANUAL }

    /**
     * @param before  the price, the old price and their version when the person decided
     * @param basis   a fingerprint of everything the decision stands on: the price, the number of units, their purchase
     * @param by      the admin
     */
    public record AgreedPrice(Tag before, int qty, Long suggestedMinor, long chosenMinor, Way way, String basis, long by, Instant at) {
    }

    public record Tag(long priceMinor, Long compareAtMinor, long version) {
    }

    public PriceChecks {
        goods = goods == null ? Map.of() : Map.copyOf(goods);
    }

    public PriceChecks with(String key, AgreedPrice c) {
        Map<String, AgreedPrice> m = new LinkedHashMap<>(goods);
        m.put(key, c);
        return new PriceChecks(schemaVersion, m);
    }
}
