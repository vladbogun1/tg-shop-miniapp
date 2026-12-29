package com.maxsolch.shop.procurement.domain.receiving;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a counted box gives the shop: which units of which lines have come, which are broken, which are put aside. Goods are told
 * apart by {@code goods} — the card with its variant. Only what the order still waits for is received; more than that, or another
 * thing, waits for a decision and holds up nothing else.
 *
 * @param complete everything expected has a number, or the person said that the box is over
 */
public record ReceiptPlan(List<Row> rows, boolean complete) {

    /** COUNT — no number yet; RECOUNT — more than expected, count once more; DISPUTED — two counts differ, nothing is taken. */
    public enum State { COUNT, RECOUNT, DISPUTED, READY }

    /**
     * @param netMinor the cost of the whole line, UAH
     * @param taken    numbers of the units that have come already, broken ones and replaced ones too
     */
    public record Expected(long lineId, String goods, int position, int ordered, int closed, long netMinor, List<Units> taken) {
        public Expected {
            taken = List.copyOf(taken);
        }

        int remaining() {
            return Math.max(0, ordered - closed - taken.stream().mapToInt(Units::qty).sum());
        }
    }

    public record Units(int from, int qty) {
    }

    /**
     * @param counted all units seen, broken ones too; null — not counted, which is not zero
     * @param again   the second count, asked when there is more than expected
     * @param marked  by the marks of the supplier: how many belong to a line; the rest goes in the order of the document
     */
    public record Count(String goods, Integer counted, Integer again, int damaged, Map<Long, Integer> marked) {
        public Count {
            marked = marked == null ? Map.of() : Map.copyOf(marked);
            if (counted != null && counted < 0 || damaged < 0 || damaged > (counted == null ? 0 : counted)) {
                throw new IllegalArgumentException(goods + ": " + counted + ", broken " + damaged);
            }
        }
    }

    /** Units of one line at one price: one row of the accounting and, when they are whole, one lot. */
    public record Receipt(long lineId, int unitFrom, int qty, long unitMinor, boolean damaged) {
    }

    /**
     * @param extra        whole units above the order, put aside
     * @param extraDamaged broken units above the order, put aside
     * @param waiting      still expected after this box
     */
    public record Row(String goods, State state, Integer counted, List<Receipt> receipts, int extra, int extraDamaged, int waiting) {
        public int accepted() {
            return sum(false);
        }

        public int damaged() {
            return sum(true);
        }

        private int sum(boolean broken) {
            return receipts.stream().filter(r -> r.damaged() == broken).mapToInt(Receipt::qty).sum();
        }
    }

    /** @param finished the person said that nothing is left in the box: what is not counted is not in it */
    public static ReceiptPlan of(List<Expected> expected, List<Count> counts, boolean finished) {
        Map<String, List<Expected>> lines = new LinkedHashMap<>();
        expected.stream().sorted(Comparator.comparingInt(Expected::position).thenComparingLong(Expected::lineId))
                .forEach(e -> lines.computeIfAbsent(e.goods(), k -> new ArrayList<>()).add(e));
        Map<String, Count> byGoods = new LinkedHashMap<>();
        counts.forEach(c -> {
            if (byGoods.put(c.goods(), c) != null) {
                throw new IllegalArgumentException("counted twice: " + c.goods());
            }
            lines.computeIfAbsent(c.goods(), k -> List.of());
        });
        List<Row> rows = new ArrayList<>();
        lines.forEach((goods, own) -> rows.add(row(goods, own, byGoods.get(goods), finished)));
        return new ReceiptPlan(List.copyOf(rows), rows.stream().noneMatch(r -> r.state() == State.COUNT && r.waiting() > 0));
    }

    private static Row row(String goods, List<Expected> lines, Count c, boolean finished) {
        int remaining = lines.stream().mapToInt(Expected::remaining).sum();
        Integer counted = c != null && c.counted() != null ? c.counted() : finished ? Integer.valueOf(0) : null;
        if (counted == null) {
            return new Row(goods, State.COUNT, null, List.of(), 0, 0, remaining);
        }
        if (counted > remaining && c.again() == null) {
            return new Row(goods, State.RECOUNT, counted, List.of(), 0, 0, remaining);
        }
        if (counted > remaining && !counted.equals(c.again())) {
            return new Row(goods, State.DISPUTED, counted, List.of(), 0, 0, remaining);
        }
        int broken = c == null ? 0 : c.damaged();
        int whole = Math.min(counted - broken, remaining);
        int brokenOrdered = Math.min(broken, remaining - whole);
        return new Row(goods, State.READY, counted, receipts(lines, c, whole, brokenOrdered), counted - broken - whole, broken - brokenOrdered,
                remaining - whole - brokenOrdered);
    }

    private static List<Receipt> receipts(List<Expected> lines, Count c, int whole, int broken) {
        List<Receipt> out = new ArrayList<>();
        int left = whole + broken;
        int good = whole;
        for (Map.Entry<Expected, Integer> e : share(lines, c, left).entrySet()) {
            int own = Math.min(good, e.getValue());
            good -= own;
            BitSet free = free(e.getKey());
            take(e.getKey(), free, own, false, out);
            take(e.getKey(), free, e.getValue() - own, true, out);
        }
        return List.copyOf(out);
    }

    /** {@code units} more of a line have come than was written down: its lowest free numbers. */
    public static List<Receipt> more(Expected e, int units) {
        if (units < 1 || units > e.remaining()) {
            throw new IllegalArgumentException(units + " more of " + e.remaining());
        }
        List<Receipt> out = new ArrayList<>();
        take(e, free(e), units, false, out);
        return List.copyOf(out);
    }

    /**
     * Other goods come instead of {@code units} of a line: they take its lowest free numbers with their purchase.
     *
     * @param extraMinor paid on top for all of them
     */
    public static List<Receipt> instead(Expected e, int units, long extraMinor) {
        if (units < 1 || units > e.remaining() || extraMinor < 0) {
            throw new IllegalArgumentException(units + " instead of " + e.remaining() + ", " + extraMinor);
        }
        List<Receipt> plain = new ArrayList<>();
        take(e, free(e), units, false, plain);
        List<Receipt> out = new ArrayList<>();
        int no = 1;
        for (Receipt r : plain) {
            for (ExactUnitCosts.Group g : ExactUnitCosts.groups(extraMinor, units, no, r.qty())) {
                out.add(new Receipt(r.lineId(), r.unitFrom() + g.unitFrom() - no, g.qty(), r.unitMinor() + g.unitMinor(), false));
            }
            no += r.qty();
        }
        return List.copyOf(out);
    }

    /** How many units each line gets: first by the marks, then in the order of the document. */
    private static Map<Expected, Integer> share(List<Expected> lines, Count c, int units) {
        Map<Expected, Integer> out = new LinkedHashMap<>();
        int left = units;
        for (Expected e : lines) {
            int marked = Math.min(left, Math.min(e.remaining(), Math.max(0, c == null ? 0 : c.marked().getOrDefault(e.lineId(), 0))));
            out.put(e, marked);
            left -= marked;
        }
        for (Expected e : lines) {
            int more = Math.min(left, e.remaining() - out.get(e));
            out.merge(e, more, Integer::sum);
            left -= more;
        }
        return out;
    }

    /** Numbers nobody has: what is no longer expected is taken off the end. */
    private static BitSet free(Expected e) {
        BitSet free = new BitSet();
        free.set(1, e.ordered() + 1);
        e.taken().forEach(u -> free.clear(u.from(), u.from() + u.qty()));
        for (int n = 0; n < e.closed() && !free.isEmpty(); n++) {
            free.clear(free.length() - 1);
        }
        return free;
    }

    /** The lowest free numbers, one receipt for every unbroken run of one price. */
    private static void take(Expected e, BitSet free, int units, boolean damaged, List<Receipt> out) {
        int left = units;
        while (left > 0) {
            int from = free.nextSetBit(0);
            int qty = Math.min(left, free.nextClearBit(from) - from);
            free.clear(from, from + qty);
            ExactUnitCosts.groups(e.netMinor(), e.ordered(), from, qty)
                    .forEach(g -> out.add(new Receipt(e.lineId(), g.unitFrom(), g.qty(), g.unitMinor(), damaged)));
            left -= qty;
        }
    }
}
