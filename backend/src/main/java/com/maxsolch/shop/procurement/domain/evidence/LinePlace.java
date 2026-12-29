package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.Stitch.Item;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A sum printed inside the block of a line is said about that line, whatever the reader called it. */
final class LinePlace {

    private LinePlace() {
    }

    static boolean inside(Row sum, Row item) {
        Box in = sum.box();
        Box of = item.box();
        if (in == null || of == null || !sum.pageId().equals(item.pageId())) {
            return false;
        }
        int middle = (in.top() + in.bottom()) / 2;
        return middle >= of.top() && middle <= of.bottom();
    }

    /** The key of the line by the key of the sum; a sum of the whole order, between two lines or outside of them is not here. */
    static Map<String, String> owners(List<Item> items, List<Row> heads) {
        Map<String, String> out = new HashMap<>();
        for (Row h : heads) {
            if (h.scope() != null && h.scope().strip().equalsIgnoreCase("order")) {
                continue;                   // the boxes are drawn by eye, and the reader saw it under all the goods
            }
            List<Item> of = items.stream().filter(i -> i.rows().stream().anyMatch(r -> inside(h, r))).toList();
            if (of.size() == 1) {
                out.put(h.key(), of.getFirst().key());
            }
        }
        return out;
    }
}
