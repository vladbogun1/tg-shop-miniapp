package com.maxsolch.shop.procurement.domain;

import java.time.Instant;
import java.util.Map;

/**
 * Units of a fixed order that will not come: nobody waits for them any more, until it is taken back.
 *
 * @param units  how many, by the line
 * @param undone null — it stands
 */
public record SupplyClosing(int id, Map<Long, Integer> units, String reason, Long by, Instant at, Instant undone) {

    public SupplyClosing {
        units = Map.copyOf(units);
    }

    public boolean live() {
        return undone == null;
    }

    public SupplyClosing undone(Instant now) {
        return new SupplyClosing(id, units, reason, by, at, now);
    }
}
