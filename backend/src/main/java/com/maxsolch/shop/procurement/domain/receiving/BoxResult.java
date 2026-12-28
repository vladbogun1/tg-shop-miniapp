package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;

import java.util.List;

/** What the receiving of a box did ({@code supply_boxes.result}); never written again. */
public record BoxResult(int schemaVersion, List<Posted> goods) {

    /**
     * @param waiting  still expected after this box
     * @param before   the price before; {@code after} — what the receiving left, a later version means somebody changed it since
     * @param heldQty  units given to the people of the queue
     * @param notified people told that the goods are here
     */
    public record Posted(String goods, int accepted, int damaged, int waiting, int stockBefore, int stockAfter, Tag before, Tag after, Way way,
                         int heldPeople, int heldQty, int notified) {
    }

    public BoxResult {
        goods = goods == null ? List.of() : List.copyOf(goods);
    }
}
