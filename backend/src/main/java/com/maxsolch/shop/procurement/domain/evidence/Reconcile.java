package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Word;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Lays two independent readings of ONE picture over each other. The order of the blocks is kept, so two equal goods stay
 * two. The score only says which blocks are the same place of the paper; it never makes a value true: every value keeps
 * all its readings, and a difference stays a difference.
 */
public final class Reconcile {

    private static final int GAP = -20;
    private static final int CLOSE = 10;
    private static final double SURE = 0.85;
    private static final Set<Kind> SUMS = EnumSet.of(Kind.SUBTOTAL, Kind.TOTAL);

    private Reconcile() {
    }

    /** @param closer the closer looks taken at single rows of this page, by the key of the row */
    static final String NOTHING_READ = "NOTHING_READ";

    public static ReconciledPage page(String pageId, ReadPage first, ReadPage second, Map<String, Block> closer, OcrPage ocr, Abilities can) {
        ReadPage a = Promotion.settled(first);
        ReadPage b = Promotion.settled(second);
        List<Block> left = a == null ? List.of() : a.blocks();
        List<Block> right = b == null ? List.of() : b.blocks();
        List<Row> rows = new ArrayList<>();
        for (Pair p : align(left, right)) {
            Block x = p.left < 0 ? null : Promotion.unlessOld(left.get(p.left), p.right, right);
            Block y = p.right < 0 ? null : Promotion.unlessOld(right.get(p.right), p.left, left);
            String key = pageId + (x != null ? "-a" + p.left : "-b" + p.right);
            Block look = SamePlace.stray(closer.get(key), p.left, p.right, left, right) ? null : closer.get(key);
            rows.add(row(key, pageId, x, y, look, p.disputed, ocr, can));
        }
        List<Hole> holes = holes(pageId, rows, b, ocr, can);
        // a picture is never lost in silence: its goods would be missing from an order that looks whole
        return new ReconciledPage(pageId, rows, rows.isEmpty() && holes.isEmpty() ? List.of(new Hole(pageId, new Box(0, 0, 1000, 1000), null, NOTHING_READ)) : holes);
    }

    private record Pair(int left, int right, boolean disputed) {
    }

    private static List<Pair> align(List<Block> a, List<Block> b) {
        int n = a.size();
        int m = b.size();
        int[][] s = new int[n][m];
        int[][] fwd = new int[n + 1][m + 1];
        int[][] back = new int[n + 1][m + 1];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                s[i][j] = SamePlace.score(a.get(i), b.get(j));
            }
        }
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= m; j++) {
                fwd[i][j] = i + j == 0 ? 0 : Math.max(Math.max(i > 0 ? fwd[i - 1][j] + GAP : LOW, j > 0 ? fwd[i][j - 1] + GAP : LOW),
                        i > 0 && j > 0 && s[i - 1][j - 1] >= SamePlace.SAME ? fwd[i - 1][j - 1] + s[i - 1][j - 1] : LOW);
            }
        }
        for (int i = n; i >= 0; i--) {
            for (int j = m; j >= 0; j--) {
                back[i][j] = i == n && j == m ? 0 : Math.max(Math.max(i < n ? back[i + 1][j] + GAP : LOW, j < m ? back[i][j + 1] + GAP : LOW),
                        i < n && j < m && s[i][j] >= SamePlace.SAME ? back[i + 1][j + 1] + s[i][j] : LOW);
            }
        }
        List<Pair> out = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && s[i][j] >= SamePlace.SAME && back[i][j] == back[i + 1][j + 1] + s[i][j]) {
                out.add(new Pair(i, j, disputed(i, j, s, fwd, back)));
                i++;
                j++;
            } else if (i < n && back[i][j] == back[i + 1][j] + GAP) {
                out.add(new Pair(i++, -1, false));
            } else {
                out.add(new Pair(-1, j++, false));
            }
        }
        return out;
    }

    private static final int LOW = SamePlace.NEVER;

    /** Is there a layout of nearly the same score where this block of A belongs to something else? */
    private static boolean disputed(int i, int j, int[][] s, int[][] fwd, int[][] back) {
        int other = LOW;
        for (int k = 0; k <= s[i].length; k++) {
            other = Math.max(other, fwd[i][k] + GAP + back[i + 1][k]);
            if (k < s[i].length && k != j && s[i][k] >= SamePlace.SAME) {
                other = Math.max(other, fwd[i][k] + s[i][k] + back[i + 1][k + 1]);
            }
        }
        return back[0][0] - other < CLOSE;
    }

    /** Another model at another price: the neighbour was looked at. */
    private static boolean other(Block t, Block x) {
        Set<String> seen = new java.util.HashSet<>(Printed.codes(t.title()));
        Set<String> read = x == null ? Set.of() : Printed.codes(x.title());
        boolean apart = !seen.isEmpty() && !read.isEmpty() && !seen.removeAll(read);
        return x == null || apart && !SamePlace.same(t.unitPrice(), x.unitPrice(), Printed::money);
    }

    private static Row row(String key, String pageId, Block first, Block second, Block look, boolean disputed, OcrPage ocr, Abilities can) {
        Block closer = useful(look, first, second) ? look : null;
        List<Block> all = java.util.Arrays.asList(first, second, closer);
        Block a = SameName.settled(first, all);
        Block b = SameName.settled(second, all);
        Block t = SameName.settled(closer, all);
        Block main = a != null ? a : b;
        // the second reader looks longer and draws the boxes better
        Box box = b != null && b.box() != null ? b.box() : main.box();
        List<Word> here = ocr == null || box == null ? List.of() : ocr.words().stream()
                .filter(w -> w.confidence() >= SURE && w.box().sameRow(box) >= 0.5).toList();
        Function<Function<Block, String>, Seen> read = f -> Seen.of(of(a, f), of(b, f), of(t, f));
        return new Row(key, pageId, kind(a, b, t), box, main.raw(), text(read.apply(Block::title), here, can),
                first(a, b, t, Block::titleRu), text(read.apply(Block::variant), here, can), first(a, b, t, Block::variantRu),
                read.apply(Block::sku), number(read.apply(Block::qty), here, can, Printed::count), read.apply(Block::setSize),
                number(read.apply(Block::unitPrice), here, can, Printed::money),
                number(read.apply(Block::lineTotal), here, can, Printed::money),
                number(read.apply(Block::amount), here, can, Printed::money), read.apply(Block::currency),
                t != null && t.scope() != null ? t.scope() : LinePlace.scope(of(a, Block::scope), of(b, Block::scope)), included(a, b, t), main.cutTop() || (b != null && b.cutTop()),
                main.cutBottom() || (b != null && b.cutBottom()), (a == null || b == null) && t == null, disputed, t != null);
    }

    /** A closer look that shows a cut row, or something neither reader saw there, is a look at the wrong place. */
    private static boolean useful(Block t, Block a, Block b) {
        if (t == null || (t.cutTop() || t.cutBottom()) && !cut(a) && !cut(b)) {
            return false;
        }
        if (t.kind() == Kind.ITEM && other(t, a) && other(t, b)) {
            return false;
        }
        return a != null && a.kind() == t.kind() || b != null && b.kind() == t.kind();
    }

    private static boolean cut(Block b) {
        return b != null && (b.cutTop() || b.cutBottom());
    }

    /** What the reader could not make out is no hole when it is a part of the row read at that very place: the shop itself shortens long names. */
    private static boolean read(Reading.Unread u, List<Row> rows) {
        String text = words(u.raw());
        return !text.isEmpty() && u.box() != null && rows.stream().filter(r -> r.box() != null && u.box().sameRow(r.box()) >= 0.5).anyMatch(r -> has(words(r.raw()), text) || has(words(r.title().shown()), text));
    }

    /** «x2» is not a part of «x20». */
    private static boolean has(String row, String text) {
        for (int at = row.indexOf(text); at >= 0; at = row.indexOf(text, at + 1)) {
            int end = at + text.length();
            boolean starts = at == 0 || !Character.isLetterOrDigit(row.charAt(at - 1)) || !Character.isLetterOrDigit(text.charAt(0));
            boolean ends = end == row.length() || !Character.isLetterOrDigit(row.charAt(end)) || !Character.isLetterOrDigit(text.charAt(text.length() - 1));
            if (starts && ends) {
                return true;
            }
        }
        return false;
    }

    private static String words(String s) {
        return Printed.plain(s).replaceAll("\\.{2,}|…", " ").replaceAll("\\s+", " ").strip();
    }

    /** Two names for one block of money are a doubt about what it is; the closer look settles it. */
    private static Kind kind(Block a, Block b, Block t) {
        if (t != null) {
            return t.kind();
        }
        if (a != null && b != null && SUMS.contains(a.kind()) && SUMS.contains(b.kind()) && a.kind() != b.kind()) {
            return Kind.SUBTOTAL; // the weaker of the two; OnlySum tells whether it is the total
        }
        return a == null ? b.kind() : b == null || a.kind() == b.kind() ? a.kind() : Kind.UNKNOWN;
    }

    private static Boolean included(Block a, Block b, Block t) {
        Boolean x = a == null ? null : a.included();
        Boolean y = b == null ? null : b.included();
        return t != null && t.included() != null ? t.included() : x == null ? y : y == null || x.equals(y) ? x : null;
    }

    private static String of(Block b, Function<Block, String> f) {
        return b == null ? null : f.apply(b);
    }

    private static String first(Block a, Block b, Block t, Function<Block, String> f) {
        return Objects.requireNonNullElseGet(of(t, f), () -> Objects.requireNonNullElseGet(of(a, f), () -> Objects.requireNonNullElse(of(b, f), "")));
    }

    /** The recognizer speaks for a number only when it saw exactly that number in the same row. */
    private static <V> Seen number(Seen seen, List<Word> here, Abilities can, Function<String, V> parse) {
        if (!can.numbers() || seen.empty()) {
            return seen;
        }
        for (V v : seen.values(parse)) {
            for (Word w : here) {
                if (v.equals(parse.apply(w.text()))) {
                    return seen.with(Seen.Source.C, w.text());
                }
            }
        }
        return seen;
    }

    private static Seen text(Seen seen, List<Word> here, Abilities can) {
        if (!can.chinese() || seen.empty() || here.isEmpty()) {
            return seen;
        }
        String all = Printed.text(String.join("", here.stream().map(Word::text).toList()));
        for (Seen.Source s : new Seen.Source[]{Seen.Source.T, Seen.Source.A, Seen.Source.B}) {
            String v = seen.by().get(s);
            if (v != null && !Printed.text(v).isEmpty() && all.contains(Printed.text(v))) {
                return seen.with(Seen.Source.C, v);
            }
        }
        return seen;
    }

    private static List<Hole> holes(String pageId, List<Row> rows, ReadPage b, OcrPage ocr, Abilities can) {
        List<Hole> out = new ArrayList<>();
        if (b != null) {
            b.unread().stream().filter(u -> !read(u, rows)).forEach(u -> out.add(new Hole(pageId, u.box(), u.raw(), Adverts.reason(u, rows))));
            long items = rows.stream().filter(Row::item).count();
            if (b.visibleItems() != null && b.visibleItems() > items) {
                out.add(new Hole(pageId, null, b.visibleItems() + " / " + items, "ITEMS_NOT_READ"));
            }
        }
        rows.stream().filter(r -> r.kind() == Kind.UNKNOWN && r.amount().only(Printed::money) != null)
                .forEach(r -> out.add(new Hole(pageId, r.box(), r.raw(), "POSSIBLE_AMOUNT")));
        if (ocr != null && can.numbers()) {
            ocr.words().stream().filter(w -> w.confidence() >= SURE && Printed.currency(w.text()) != null && Printed.money(w.text()) != null)
                    .filter(w -> rows.stream().noneMatch(r -> r.box() != null && w.box().sameRow(r.box()) >= 0.5))
                    .forEach(w -> out.add(new Hole(pageId, w.box(), w.text(), "POSSIBLE_AMOUNT")));
        }
        return out;
    }
}
