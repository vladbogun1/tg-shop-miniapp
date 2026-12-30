package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Question.Place;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Makes documents out of pictures: several orders in one upload are told apart, the goods seen on two neighbouring
 * screenshots become one line only when the pictures themselves prove the overlap or a person says so. The total of the
 * order never decides which line is extra.
 */
final class Stitch {

    private static final int EDGE = 20;
    private static final int WHOLE = 1000;

    /** A line of a document; {@code rows} — every place it is seen at, the fullest first. */
    record Item(String key, List<Row> rows) {
        Row row() {
            return rows.getFirst();
        }

        List<Place> places() {
            return rows.stream().map(r -> new Place(r.pageId(), r.box())).toList();
        }
    }

    /** Goods at the end of one picture that look like the ones at the beginning of the next: one purchase or two. */
    record Seam(String key, String basis, List<Row> above, List<Row> below) {
    }

    record Document(String key, List<Row> heads, List<Item> items, List<Seam> seams, List<Hole> holes) {
    }

    private Stitch() {
    }

    /** @param whole the document is an order of its own: its goods meet its own total to the cent */
    static List<Document> documents(List<ReconciledPage> pages, List<ReviewInput.Overlap> overlaps, Facts facts, Predicate<Document> whole) {
        List<Row> rows = pages.stream().flatMap(p -> p.rows().stream()).toList();
        List<Document> out = new ArrayList<>();
        for (List<Row> part : split(rows)) {
            out.addAll(orders(part, p -> of(p, pages, out, overlaps, facts), whole));
        }
        List<Hole> lost = pages.stream().filter(p -> p.rows().isEmpty()).flatMap(p -> p.holes().stream()).toList();
        if (!lost.isEmpty()) {
            // a picture nothing was read on is still a picture of some order
            if (out.isEmpty()) {
                out.add(new Document(lost.getFirst().pageId(), List.of(), List.of(), List.of(), new ArrayList<>()));
            }
            out.getLast().holes().addAll(lost);
        }
        return out;
    }

    /** The rows with one number, or without any: other ways to read them count only when the goods meet their own totals. */
    private static List<Document> orders(List<Row> rows, Function<List<List<Row>>, List<Document>> made, Predicate<Document> whole) {
        List<Document> printed = made.apply(List.of(rows));
        List<Row> named = OnlySum.asTotal(rows);
        List<List<List<Row>>> ways = new ArrayList<>(List.of(OrdersByTotal.split(rows)));
        if (!named.equals(rows)) {
            ways.add(OrdersByTotal.split(named));
            ways.add(List.of(named));
        }
        boolean repeats = !printed.getFirst().seams().isEmpty();
        return ways.stream().filter(w -> w.size() > 1 || w != ways.getFirst()).map(made)
                // goods proven to be the same on two pictures are not bought twice
                .filter(d -> d.stream().mapToInt(x -> x.items().size()).sum() == printed.getFirst().items().size())
                .filter(d -> named.equals(rows) || d.stream().noneMatch(OnlySum::before))
                .filter(d -> d.stream().allMatch(x -> whole.test(x) || !repeats && x != d.getFirst() && OrdersByTotal.unfinished(x)))
                .findFirst().orElseGet(() -> repeats || printed.stream().allMatch(whole) ? printed : counted(rows, printed, made));
    }

    private static List<Document> counted(List<Row> rows, List<Document> printed, Function<List<List<Row>>, List<Document>> made) {
        List<List<Row>> parts = OrdersByTotal.byCount(rows);
        return parts.size() > 1 ? made.apply(parts) : printed;
    }

    private static List<Document> of(List<List<Row>> parts, List<ReconciledPage> pages, List<Document> before, List<ReviewInput.Overlap> overlaps,
                                     Facts facts) {
        List<Document> out = new ArrayList<>();
        for (List<Row> part : parts) {
            Set<String> own = new LinkedHashSet<>(part.stream().map(Row::pageId).toList());
            List<Hole> holes = new ArrayList<>();
            // a picture shared by two orders keeps its holes with the first of them
            pages.stream().filter(p -> own.contains(p.pageId()) && java.util.stream.Stream.concat(before.stream(), out.stream()).noneMatch(d -> seenOn(d, p.pageId())))
                    .forEach(p -> holes.addAll(p.holes()));
            out.add(document(part, new ArrayList<>(own), overlaps, facts, holes));
        }
        return out;
    }

    private static boolean seenOn(Document d, String pageId) {
        return d.heads().stream().anyMatch(r -> r.pageId().equals(pageId))
                || d.items().stream().anyMatch(i -> i.rows().stream().anyMatch(r -> r.pageId().equals(pageId)));
    }

    /** Marketplaces print the order number above the goods or under them; the first one in the upload tells which. */
    private static List<List<Row>> split(List<Row> rows) {
        Kind mark = distinct(rows, Kind.ORDER_NO) > 1 ? Kind.ORDER_NO : distinct(rows, Kind.ORDER_NO) == 0 && distinct(overGoods(rows), Kind.SELLER) > 1 ? Kind.SELLER : null;
        if (mark == null) {
            return rows.isEmpty() ? List.of() : List.of(rows);
        }
        int firstMark = indexOf(rows, mark);
        boolean goodsFirst = mark == Kind.ORDER_NO && rows.subList(0, firstMark).stream().anyMatch(Row::item);
        boolean under = goodsFirst && !above(rows);
        List<List<Row>> out = new ArrayList<>();
        List<Row> now = new ArrayList<>();
        String current = null;
        boolean closed = false;
        List<Row> marks = mark == Kind.SELLER ? overGoods(rows) : rows;
        for (Row r : rows) {
            String value = r.kind() == mark && marks.contains(r) ? name(r) : null;
            boolean next = under ? closed && (r.item() || r.kind() == Kind.SELLER)
                    : value != null && (current == null ? goodsFirst : !value.equals(current));
            if (next) {
                List<Row> carried = under ? List.of() : tail(now);
                now.subList(now.size() - carried.size(), now.size()).clear();
                out.add(now);
                now = new ArrayList<>(carried);
                closed = false;
            }
            now.add(r);
            if (value != null) {
                current = value;
                closed = true;
            }
        }
        out.add(now);
        return out;
    }

    /** A shop is named over its goods: a name with no goods after it (often it is the colour of the last ones) begins no order. */
    private static List<Row> overGoods(List<Row> rows) {
        int last = rows.size();
        while (last > 0 && !rows.get(last - 1).item()) {
            last--;
        }
        return rows.subList(0, last);
    }

    /** Every number is printed over the goods of its own picture; the goods before the first of them are of an order whose number is not seen. */
    private static boolean above(List<Row> rows) {
        return rows.stream().filter(r -> r.kind() == Kind.ORDER_NO).allMatch(mark -> {
            List<Row> page = rows.stream().filter(r -> r.pageId().equals(mark.pageId())).toList();
            int at = page.indexOf(mark);
            return page.subList(0, at).stream().noneMatch(Row::item) && page.subList(at, page.size()).stream().anyMatch(Row::item);
        });
    }

    /** The shop name printed right above the next order number belongs to the next order. */
    private static List<Row> tail(List<Row> now) {
        int n = now.size();
        return n > 1 && now.get(n - 1).kind() == Kind.SELLER ? List.of(now.get(n - 1)) : List.of();
    }

    private static int indexOf(List<Row> rows, Kind k) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).kind() == k) {
                return i;
            }
        }
        return -1;
    }

    static long distinct(List<Row> rows, Kind k) {
        return rows.stream().filter(r -> r.kind() == k).map(Stitch::name).filter(s -> !s.isEmpty()).distinct().count();
    }

    static String name(Row r) {
        String shown = r.amount().shown() != null ? r.amount().shown() : r.raw();
        String s = Printed.text(r.kind() == Kind.ORDER_NO ? SupplyOrderKey.number(shown) : shown);
        return r.kind() == Kind.ORDER_NO ? s.replaceAll("[^0-9a-z]", "") : s;
    }

    private static Document document(List<Row> rows, List<String> pages, List<ReviewInput.Overlap> overlaps, Facts facts, List<Hole> holes) {
        List<Item> items = new ArrayList<>();
        List<Seam> seams = new ArrayList<>();
        String before = null;
        for (String page : pages) {
            List<Row> here = rows.stream().filter(r -> r.item() && r.pageId().equals(page)).toList();
            int repeats = 0;
            if (before != null && !here.isEmpty()) {
                String upper = before;
                List<Item> last = lastOf(items, upper);
                repeats = run(last.stream().map(i -> on(i, upper)).toList(), here);
                if (repeats > 0) {
                    List<Row> above = last.subList(last.size() - repeats, last.size()).stream().map(i -> on(i, upper)).toList();
                    List<Row> below = here.subList(0, repeats);
                    Seam seam = new Seam(before + "+" + page, Fingerprint.of(texts(above), texts(below)), above, below);
                    String said = facts.get(seam.key(), Field.REPEAT, seam.basis());
                    if (!proven(overlaps, above, below) && !"ONE".equals(said)) {
                        repeats = 0;
                        if (said == null) {
                            seams.add(seam);
                        }
                    }
                } else {
                    torn(last, here, holes);
                }
            }
            for (int i = 0; i < repeats; i++) {
                int at = items.size() - repeats + i;
                items.set(at, join(items.get(at), here.get(i)));
            }
            here.stream().skip(repeats).forEach(r -> items.add(new Item(r.key(), List.of(r))));
            if (!here.isEmpty()) {
                before = page;
            }
        }
        return new Document(rows.getFirst().key(), rows.stream().filter(r -> !r.item()).toList(), items, seams, holes);
    }

    private static List<Item> lastOf(List<Item> items, String page) {
        return items.stream().filter(i -> i.rows().stream().anyMatch(r -> r.pageId().equals(page))).toList();
    }

    private static Row on(Item i, String page) {
        return i.rows().stream().filter(r -> r.pageId().equals(page)).findFirst().orElse(i.row());
    }

    private static List<String> texts(List<Row> rows) {
        return rows.stream().map(r -> Fingerprint.of(r.title(), r.variant(), r.qty(), r.unit(), r.total())).toList();
    }

    /** How many goods at the end of the upper picture repeat, in the same order, at the beginning of the lower one. */
    private static int run(List<Row> above, List<Row> below) {
        for (int n = Math.min(above.size(), below.size()); n > 0; n--) {
            boolean all = true;
            for (int i = 0; i < n && all; i++) {
                all = alike(above.get(above.size() - n + i), below.get(i));
            }
            if (all) {
                return n;
            }
        }
        return 0;
    }

    private static boolean alike(Row a, Row b) {
        boolean cut = a.cutTop() || a.cutBottom() || b.cutTop() || b.cutBottom();
        return title(a, b, cut) && fits(a.variant(), b.variant(), Printed::text, cut) && fits(a.qty(), b.qty(), Printed::count, cut)
                && fits(a.unit(), b.unit(), Printed::money, cut) && fits(a.total(), b.total(), Printed::money, cut);
    }

    private static boolean title(Row a, Row b, boolean cut) {
        String x = Printed.text(a.title().shown()).replace("…", "");
        String y = Printed.text(b.title().shown()).replace("…", "");
        if (x.isEmpty() || y.isEmpty()) {
            return cut && !(x.isEmpty() && y.isEmpty() && a.variant().empty() && b.variant().empty());
        }
        return x.equals(y) || (cut && (x.startsWith(y) || y.startsWith(x) || x.endsWith(y) || y.endsWith(x)));
    }

    private static <V> boolean fits(Seen a, Seen b, Function<String, V> parse, boolean cut) {
        Set<V> x = a.values(parse);
        Set<V> y = b.values(parse);
        return x.isEmpty() || y.isEmpty() ? cut || x.equals(y) : x.stream().anyMatch(y::contains);
    }

    private static boolean proven(List<ReviewInput.Overlap> overlaps, List<Row> above, List<Row> below) {
        return overlaps.stream().anyMatch(o -> o.above().equals(above.getFirst().pageId()) && o.below().equals(below.getFirst().pageId())
                && java.util.stream.IntStream.range(0, above.size()).allMatch(i -> samePlace(o, above.get(i).box(), below.get(i).box())));
    }

    /**
     * Both boxes lie in the shared part, or they are the same place of the picture: the edge of a strip often goes through a row, and
     * then a part of it is outside. The boxes are drawn by eye, so half of the smaller one is enough.
     */
    private static boolean samePlace(ReviewInput.Overlap o, Reading.Box above, Reading.Box below) {
        if (above == null || below == null) {
            return false;
        }
        if (above.top() >= o.from() - EDGE && below.bottom() <= o.to() + EDGE) {
            return true;
        }
        double scale = o.to() / (double) (WHOLE - o.from());
        double top = Math.max(0, (above.top() - o.from()) * scale);
        double bottom = (above.bottom() - o.from()) * scale;
        double end = Math.min(o.to(), below.bottom());
        double common = Math.min(bottom, end) - Math.max(top, below.top());
        return common > 0 && common * 2 >= Math.min(bottom - top, end - below.top());
    }

    /** A line cut by the edge of a picture that does not go on at the next one: something was between them. */
    private static void torn(List<Item> last, List<Row> here, List<Hole> holes) {
        if (!last.isEmpty() && last.getLast().row().cutBottom() && !here.isEmpty()) {
            Row r = last.getLast().row();
            holes.add(new Hole(r.pageId(), r.box(), r.raw(), "CUT"));
        }
    }

    private static Item join(Item i, Row r) {
        Row a = i.row();
        boolean aCut = a.cutTop() || a.cutBottom();
        boolean rCut = r.cutTop() || r.cutBottom();
        Row main = aCut && !rCut ? r : a;
        Row other = main == a ? r : a;
        Row full = new Row(i.key(), main.pageId(), Kind.ITEM, main.box(), main.raw(), either(main.title(), other.title()),
                either(main.titleRu(), other.titleRu()), either(main.variant(), other.variant()), either(main.variantRu(), other.variantRu()),
                either(main.sku(), other.sku()), either(main.qty(), other.qty()), either(main.setSize(), other.setSize()),
                either(main.unit(), other.unit()), either(main.total(), other.total()), either(main.amount(), other.amount()),
                either(main.currency(), other.currency()), main.scope(), main.included(), aCut && rCut, false, main.one() && other.one(),
                main.disputed(), main.looked() || other.looked());
        List<Row> rows = new ArrayList<>(List.of(full, other));
        i.rows().stream().skip(1).forEach(rows::add);
        return new Item(i.key(), rows);
    }

    private static Seen either(Seen a, Seen b) {
        return a.empty() ? b : a;
    }

    private static String either(String a, String b) {
        return a == null || a.isBlank() ? b : a;
    }
}
