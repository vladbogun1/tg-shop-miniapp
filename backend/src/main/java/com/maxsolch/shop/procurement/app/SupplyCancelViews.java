package com.maxsolch.shop.procurement.app;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** What a person is asked and told before a part of an order is given up. */
public final class SupplyCancelViews {

    /** What happens to the people nobody brings the goods to any more. CLOSE — they are told and leave the queue; KEEP — they wait without a term. */
    public enum SupplyQueueAction { KEEP, CLOSE }

    /**
     * @param whole    the supply is cancelled: nothing of it came and nothing is left to wait for
     * @param people   waiting for goods nobody else brings; 0 — nothing to choose
     * @param choices  what may be done with them
     * @param expenses the delivery is already paid for: the expense stays with the supply
     */
    public record SupplyCancelPreview(String token, Instant expires, boolean whole, List<SupplyCancelRow> rows, int people,
                                      Set<SupplyQueueAction> choices, boolean expenses) {
    }

    /**
     * @param units     that will not come
     * @param people    waiting in the queue, {@code held} — those who already have units kept: nothing changes for them
     * @param elsewhere another line or supply still brings these goods: the queue waits for it
     */
    public record SupplyCancelRow(String goods, String title, String variant, String picture, int units, int people, int held, boolean elsewhere) {
    }

    private SupplyCancelViews() {
    }
}
