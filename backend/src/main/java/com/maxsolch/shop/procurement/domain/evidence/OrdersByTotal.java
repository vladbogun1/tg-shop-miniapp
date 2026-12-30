package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Orders of one shop that print no number (Temu): goods, their total, then other goods and another total. It is only a way to
 * divide them; whoever asks must check that every part meets its own total, otherwise it is one order read badly.
 */
final class OrdersByTotal {

    private static final Set<Kind> STARTS = EnumSet.of(Kind.SELLER, Kind.ITEM_COUNT, Kind.ITEM);

    private OrdersByTotal() {
    }

    /** One part — there is nothing to divide by. */
    static List<List<Row>> split(List<Row> rows) {
        if (Stitch.distinct(rows, Kind.ORDER_NO) > 0 || Stitch.distinct(rows, Kind.SELLER) > 1) {
            return List.of(rows);
        }
        List<List<Row>> out = new ArrayList<>();
        List<Row> now = new ArrayList<>();
        Row total = null;
        for (Row r : rows) {
            if (total != null && (!r.pageId().equals(total.pageId()) || STARTS.contains(r.kind()))) {
                out.add(now);
                now = new ArrayList<>();
                total = null;
            }
            now.add(r);
            if (r.kind() == Kind.TOTAL && now.stream().anyMatch(Row::item)) {
                total = r;
            }
        }
        out.add(now);
        return orders(out) ? out : List.of(rows);
    }

    /**
     * Every picture with goods says how many pieces its order has («9 товарів»): a picture with another number, or one after an order
     * that already has all its pieces, begins the next order. One part — the pictures do not say it.
     */
    static List<List<Row>> byCount(List<Row> rows) {
        if (Stitch.distinct(rows, Kind.ORDER_NO) > 0 || Stitch.distinct(rows, Kind.SELLER) > 1) {
            return List.of(rows);
        }
        List<List<Row>> out = new ArrayList<>(List.of(new ArrayList<>()));
        Integer count = null;
        int have = 0;
        for (List<Row> page : rows.stream().collect(Collectors.groupingBy(Row::pageId, LinkedHashMap::new, Collectors.toList())).values()) {
            if (page.stream().anyMatch(Row::item)) {
                Set<Integer> printed = Adverts.printed(page);
                int pieces = pieces(page);
                if (printed.size() != 1 || pieces == 0 || pieces > printed.iterator().next()) {
                    return List.of(rows);
                }
                Integer now = printed.iterator().next();
                if (count != null && (!now.equals(count) || have == count)) {
                    out.add(new ArrayList<>());
                    have = 0;
                }
                count = now;
                have += pieces;
            }
            out.getLast().addAll(page);
        }
        return out;
    }

    /** 0 — the quantity of some goods is not known. */
    static int pieces(List<Row> page) {
        List<Integer> all = page.stream().filter(Row::item).map(r -> r.qty().only(Printed::count)).toList();
        return all.contains(null) ? 0 : all.stream().mapToInt(Integer::intValue).sum();
    }

    /** Goods on the pictures after a finished order, whose own total is on no picture: a person is asked about it. */
    static boolean unfinished(Stitch.Document d) {
        return !d.items().isEmpty() && d.heads().stream().noneMatch(r -> r.kind() == Kind.TOTAL);
    }

    /** The same total twice is one order on two pictures; only the last order may be without its total. */
    private static boolean orders(List<List<Row>> parts) {
        Set<Long> totals = new HashSet<>();
        List<Row> last = parts.getLast();
        boolean open = parts.size() > 1 && last.stream().noneMatch(r -> r.kind() == Kind.TOTAL) && last.stream().anyMatch(Row::item)
                && !last.getFirst().pageId().equals(parts.get(parts.size() - 2).getLast().pageId());
        return parts.stream().filter(p -> !open || p != last).allMatch(p -> p.stream().anyMatch(Row::item)
                && p.stream().filter(r -> r.kind() == Kind.TOTAL).map(r -> r.amount().only(Printed::money)).allMatch(t -> t != null && totals.add(t))
                && p.stream().anyMatch(r -> r.kind() == Kind.TOTAL));
    }
}
