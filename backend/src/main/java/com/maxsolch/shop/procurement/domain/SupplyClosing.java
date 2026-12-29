package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Units of a fixed order that will not come: nobody waits for them any more, until it is taken back.
 *
 * @param units  how many, by the line
 * @param undone null — it stands
 * @param lost   the supplier has kept the money for them
 */
public record SupplyClosing(int id, Map<Long, Integer> units, String reason, Long by, Instant at, Instant undone, boolean lost) {

    public SupplyClosing {
        units = Map.copyOf(units);
    }

    public boolean live() {
        return undone == null;
    }

    /** {@code units} of the line have come after all: they are taken out of what was given up last. */
    public static List<SupplyClosing> without(List<SupplyClosing> all, long line, int units, Instant now) {
        List<SupplyClosing> out = new ArrayList<>(all);
        int left = units;
        for (int i = out.size() - 1; i >= 0 && left > 0; i--) {
            SupplyClosing c = out.get(i);
            int n = c.live() ? Math.min(left, c.units().getOrDefault(line, 0)) : 0;
            if (n > 0) {
                Map<Long, Integer> rest = new HashMap<>(c.units());
                rest.computeIfPresent(line, (l, had) -> had == n ? null : Integer.valueOf(had - n));
                out.set(i, rest.isEmpty() ? c.undone(now) : new SupplyClosing(c.id(), rest, c.reason(), c.by(), c.at(), null, c.lost()));
                left -= n;
            }
        }
        return out;
    }

    public SupplyClosing undone(Instant now) {
        return new SupplyClosing(id, units, reason, by, at, now, lost);
    }

    /** What was paid for goods that will not come and was not given back, kopecks. The last units of a line are the given up ones. */
    public static long lostMinor(List<SupplyClosing> all, List<SupplyLine> own) {
        long sum = 0;
        for (SupplyLine l : own) {
            int n = Math.min(l.getQtyClosed(), all.stream().filter(c -> c.live() && c.lost()).mapToInt(c -> c.units().getOrDefault(l.getId(), 0)).sum());
            if (n > 0 && l.getNetUahMinor() != null) {
                sum += ExactUnitCosts.groups(l.getNetUahMinor(), l.getQtyOrdered(), l.getQtyOrdered() - l.getQtyClosed() + 1, n).stream()
                        .mapToLong(ExactUnitCosts.Group::totalMinor).sum();
            }
        }
        return sum;
    }
}
