package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Count;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a person counted in a box ({@code supply_boxes.counts}): by goods; a thing the shop does not know has a key of its own. */
public record BoxCounts(int schemaVersion, Map<String, Counted> goods) {

    /** Goods with this prefix are not in the catalogue. */
    public static final String UNKNOWN = "?";
    public static final BoxCounts EMPTY = new BoxCounts(1, Map.of());

    /** @param title only of a thing that is not in the catalogue */
    public record Counted(String title, Integer counted, Integer again, int damaged, Map<Long, Integer> marked) {
        public Counted {
            marked = marked == null ? Map.of() : Map.copyOf(marked);
        }

        /** The whole row in one string: a person says what they saw, and another number of somebody else is not lost. */
        public String said() {
            String marks = new java.util.TreeMap<>(marked).entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(java.util.stream.Collectors.joining(","));
            return counted + ";" + (again == null ? "" : again) + ";" + damaged + ";" + marks + ";" + (title == null ? "" : title);
        }
    }

    public BoxCounts {
        goods = goods == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(goods));
    }

    public static boolean unknown(String goods) {
        return goods.startsWith(UNKNOWN);
    }

    /** Empty — not counted. */
    public String said(String key) {
        Counted c = goods.get(key);
        return c == null ? "" : c.said();
    }

    /** Null takes the goods away. */
    public BoxCounts with(String key, Counted c) {
        Map<String, Counted> m = new LinkedHashMap<>(goods);
        if (c == null) {
            m.remove(key);
        } else {
            m.put(key, c);
        }
        return new BoxCounts(schemaVersion, m);
    }

    /** The same count without the marks of lines that are not there any more. */
    public BoxCounts markedOnly(Set<Long> lines) {
        Map<String, Counted> m = new LinkedHashMap<>();
        goods.forEach((k, c) -> m.put(k, new Counted(c.title(), c.counted(), c.again(), c.damaged(),
                lines.containsAll(c.marked().keySet()) ? c.marked() : Map.of())));
        return new BoxCounts(schemaVersion, m);
    }

    /** An unknown thing is put aside whatever its number is: there is nothing to count it against once more. */
    public List<Count> forPlan() {
        return goods.entrySet().stream().map(e -> {
            Counted c = e.getValue();
            return new Count(e.getKey(), c.counted(), unknown(e.getKey()) ? c.counted() : c.again(), c.damaged(), c.marked());
        }).toList();
    }
}
