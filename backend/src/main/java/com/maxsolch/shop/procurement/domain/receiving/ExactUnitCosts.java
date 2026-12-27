package com.maxsolch.shop.procurement.domain.receiving;

import java.util.ArrayList;
import java.util.List;

/**
 * The purchase of a supplier line spread over its units to the kopeck: 100,00 ₴ / 3 = one unit of 33,34 and two of
 * 33,33. Unit numbers start at 1 and keep their price for good, so a line that arrives in several boxes costs the same
 * as one that arrives at once. Units of one price form a {@link Group} — one receipt row and one FIFO lot.
 */
public final class ExactUnitCosts {

    /** {@code qty} units starting with number {@code unitFrom}, each bought for {@code unitMinor}. */
    public record Group(int unitFrom, int qty, long unitMinor) {

        public long totalMinor() {
            return Math.multiplyExact(unitMinor, (long) qty);
        }
    }

    private ExactUnitCosts() {
    }

    /** Units {@code unitFrom … unitFrom + count - 1} of a line of {@code lineQty} units bought for {@code lineMinor}. */
    public static List<Group> groups(long lineMinor, int lineQty, int unitFrom, int count) {
        if (lineMinor < 0 || lineQty < 1 || unitFrom < 1 || count < 1 || (long) unitFrom + count - 1 > lineQty) {
            throw new IllegalArgumentException("units " + unitFrom + "+" + count + " of " + lineQty + ", " + lineMinor);
        }
        long unit = lineMinor / lineQty;
        int dearer = (int) (lineMinor % lineQty);            // units 1 … dearer cost one kopeck more
        int inDearer = Math.max(0, Math.min(count, dearer - unitFrom + 1));
        List<Group> out = new ArrayList<>(2);
        if (inDearer > 0) {
            out.add(new Group(unitFrom, inDearer, unit + 1));
        }
        if (count > inDearer) {
            out.add(new Group(unitFrom + inDearer, count - inDearer, unit));
        }
        return out;
    }
}
