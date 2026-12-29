package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.Stitch.Item;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A sum printed inside the block of a line is said about that line, whatever the reader called it. */
final class LinePlace {

    private static final Set<String> LINE = Set.of("item", "line", "unit");
    private static final String MIXED = "mixed";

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

    /** The reader saw it at a line, not under the goods. */
    static boolean ofLine(String scope) {
        return scope != null && LINE.contains(scope.strip().toLowerCase(Locale.ROOT));
    }

    /** What the two readers say: one of them saw it at a line, the other one did not. */
    static String scope(String a, String b) {
        return a == null ? b : b == null || ofLine(a) == ofLine(b) ? a : MIXED;
    }

    /** The reader and the place on the picture say the same about whose sum it is. */
    static boolean clear(Row sum, boolean atLine) {
        return !MIXED.equals(sum.scope()) && ofLine(sum.scope()) == atLine;
    }

    /** The key of the line by the key of the sum; a sum between two lines, or outside of them, is not here. */
    static Map<String, String> owners(List<Item> items, List<Row> heads) {
        Map<String, String> out = new HashMap<>();
        for (Row h : heads) {
            List<Item> of = items.stream().filter(i -> i.rows().stream().anyMatch(r -> inside(h, r))).toList();
            if (of.size() == 1) {
                out.put(h.key(), of.getFirst().key());
            }
        }
        return out;
    }
}
