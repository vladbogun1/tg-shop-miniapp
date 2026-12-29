package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.Stitch.Item;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;

/**
 * A marketplace may print two prices at one line: the old one and, under it, what is paid after the promotion. A reader may
 * take the second for a discount. What it is follows from the arithmetic and not from the words: the smaller sums printed
 * inside the lines are the prices of one piece when, taken so for all the lines at once, they meet the printed total to the cent.
 *
 * @param numbers the lines at the prices that were paid
 * @param inner   keys of the rows that turned out to be those prices, not discounts
 */
record PaidPrice(Map<Item, LineNumbers> numbers, Set<String> inner) {

    private static final Set<Kind> SUMS = EnumSet.of(Kind.DISCOUNT, Kind.COUPON, Kind.STRUCK_PRICE, Kind.UNKNOWN);

    /** null — no line has a second price, or some line cannot be counted. */
    static PaidPrice of(List<Item> items, List<Row> heads, Map<Item, LineNumbers> read) {
        Map<Item, LineNumbers> out = new LinkedHashMap<>();
        Set<String> inner = new HashSet<>();
        for (Item i : items) {
            LineNumbers n = read.get(i);
            List<Row> within = heads.stream().filter(h -> SUMS.contains(h.kind()) && inside(h, i.row())).toList();
            Long paid = n.unitProof().status() == Status.MANUAL ? null : least(i.row(), within, n);
            if (paid != null && n.qty() != null) {
                out.put(i, n.paid(paid));
                within.forEach(h -> inner.add(h.key()));
            } else if (n.grossMinor() != null) {
                out.put(i, n);
            } else {
                return null;
            }
        }
        return inner.isEmpty() && out.equals(read) ? null : new PaidPrice(out, inner);
    }

    List<Row> rest(List<Row> heads) {
        return heads.stream().filter(h -> !inner.contains(h.key())).toList();
    }

    /** The smallest sum of the line that is below its price; the price itself may have been read as the smaller one already. */
    private static Long least(Row item, List<Row> within, LineNumbers n) {
        Set<Long> units = item.unit().values(Printed::money);
        if (units.isEmpty()) {
            return null;
        }
        long most = units.stream().mapToLong(Long::longValue).max().orElseThrow();
        List<Seen> seen = new ArrayList<>(List.of(item.amount()));
        within.forEach(h -> seen.add(h.amount()));
        LongStream sums = seen.stream().flatMap(s -> s.values(Printed::money).stream()).mapToLong(Long::longValue);
        long least = sums.filter(v -> v > 0 && v < most).min().orElse(0);
        return least == 0 || n.unitMinor() != null && n.unitMinor() <= least ? null : least;
    }

    private static boolean inside(Row sum, Row item) {
        Box in = sum.box();
        Box of = item.box();
        if (in == null || of == null || !sum.pageId().equals(item.pageId())) {
            return false;
        }
        int middle = (in.top() + in.bottom()) / 2;
        return middle >= of.top() && middle <= of.bottom();
    }
}
