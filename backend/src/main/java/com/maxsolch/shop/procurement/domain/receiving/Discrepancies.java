package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What of a box was put aside and waits for a decision ({@code supply_boxes.discrepancies}). */
public record Discrepancies(int schemaVersion, List<Item> items) {

    public static final Discrepancies NONE = new Discrepancies(1, List.of());

    /** EXTRA — more than ordered, OTHER — goods nobody ordered here, UNKNOWN — not in the catalogue, DISPUTED — two counts differ. */
    public enum Kind { EXTRA, OTHER, UNKNOWN, DISPUTED }

    /**
     * @param id      within the box
     * @param title   only of a thing that is not in the catalogue
     * @param qty     units put aside; of a disputed one — the first count
     * @param damaged of them broken
     * @param again   the second count of a disputed one
     */
    public record Item(int id, String goods, String title, Kind kind, int qty, int damaged, Integer again) {
    }

    public Discrepancies {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** @param ordered the goods of the order, received ones too */
    public static Discrepancies of(ReceiptPlan plan, BoxCounts counts, Set<String> ordered) {
        List<Item> out = new ArrayList<>();
        Map<String, BoxCounts.Counted> all = counts.goods();
        for (Row r : plan.rows()) {
            BoxCounts.Counted c = all.get(r.goods());
            if (r.state() == State.DISPUTED) {
                out.add(new Item(out.size() + 1, r.goods(), null, Kind.DISPUTED, r.counted(), c.damaged(), c.again()));
            } else if (r.extra() + r.extraDamaged() > 0) {
                Kind kind = BoxCounts.unknown(r.goods()) ? Kind.UNKNOWN : ordered.contains(r.goods()) ? Kind.EXTRA : Kind.OTHER;
                out.add(new Item(out.size() + 1, r.goods(), c.title(), kind, r.extra() + r.extraDamaged(), r.extraDamaged(), null));
            }
        }
        return new Discrepancies(1, out);
    }
}
