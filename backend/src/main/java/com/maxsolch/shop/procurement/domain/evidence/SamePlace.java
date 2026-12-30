package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * How much two blocks of two readings look like the same place of one picture. It makes no value true: what the readers saw
 * differently stays a difference. A block without a pair is counted as goods of its own, so names spelled a little differently must not part them.
 */
final class SamePlace {

    /** From here on two blocks may be one. */
    static final int SAME = 40;
    static final int NEVER = Integer.MIN_VALUE / 4;
    private static final double ALIKE = 0.7;
    /** One letter read differently must not make a second order of them. */
    private static final Set<Kind> NAMES = EnumSet.of(Kind.SELLER, Kind.ORDER_NO);

    private SamePlace() {
    }

    static int score(Block a, Block b) {
        if ((a.kind() == Kind.ITEM) != (b.kind() == Kind.ITEM)) {
            return NEVER;
        }
        if (a.kind() != Kind.ITEM) {
            boolean amounts = same(a.amount(), b.amount(), Printed::money);
            boolean text = same(a.raw(), b.raw(), Printed::text);
            int kind = a.kind() == b.kind() ? 30 : 0;
            boolean nearly = !text && !amounts && NAMES.contains(a.kind()) && a.kind() == b.kind() && alike(said(a), said(b)) >= ALIKE;
            return kind + (nearly ? 10 : 0) + (amounts ? 20 : 0) + (text ? 20 : 0) + (near(a, b) ? 10 : 0);
        }
        return (near(a, b) ? 20 : 0) + likeness(a, b);
    }

    /** The same goods, wherever they are on the picture. */
    private static int likeness(Block a, Block b) {
        int s = names(a, b);
        s += same(a.variant(), b.variant(), Printed::option) || (blank(a.variant()) && blank(b.variant())) ? 15 : 0;
        s += same(a.qty(), b.qty(), Printed::count) ? 10 : 0;
        return s + (money(a, b) ? 10 : 0);
    }

    /** A closer look that shows other goods of the page rather than the ones it was asked about. */
    static boolean stray(Block look, int at, int bt, List<Block> left, List<Block> right) {
        if (look == null || look.kind() != Kind.ITEM) {
            return false;
        }
        Block a = at < 0 ? null : left.get(at);
        Block b = bt < 0 ? null : right.get(bt);
        int own = Math.max(a == null ? NEVER : likeness(look, a), b == null ? NEVER : likeness(look, b));
        return Stream.concat(left.stream(), right.stream()).filter(x -> x.kind() == Kind.ITEM && x != a && x != b).anyMatch(x -> likeness(look, x) > own);
    }

    private static int names(Block a, Block b) {
        Set<String> x = Printed.codes(a.title());
        Set<String> y = Printed.codes(b.title());
        if (same(a.title(), b.title(), Printed::text) || !x.isEmpty() && x.equals(y)) {
            return 25;
        }
        if (blank(a.sku()) != blank(b.sku()) && full(a).equals(full(b))) {
            return 25;                      // one of the readers wrote the brand apart
        }
        if (blank(a.title()) && blank(b.title())) {
            return blank(a.variant()) && blank(b.variant()) && money(a, b) ? 15 : 0;       // only a price on the picture, and it is the same
        }
        String left = name(a);
        String right = name(b);
        if (blank(a.variant()) != blank(b.variant()) && !Printed.codes(left).isEmpty() && Printed.codes(left).equals(Printed.codes(right))) {
            return 40;                      // one of the readers took the variant for the end of the name
        }
        // the variant may be a part of the name here too, and then the name is longer
        boolean alike = Stream.of(alike(a.title(), b.title()), alike(left, right), alike(branded(a), branded(b))).anyMatch(share -> share >= ALIKE);
        if (alike && money(a, b)) {
            return 25;
        }
        return x.isEmpty() || y.isEmpty() || alike || longer(branded(a), branded(b)) ? 0 : -25;
    }

    /** «U2 V2» and «U2 V2 Ultimate»: one of the readers may have lost the end. The difference itself is asked about. */
    private static boolean longer(String a, String b) {
        String x = Printed.text(a);
        String y = Printed.text(b);
        return x.startsWith(y) || y.startsWith(x);
    }

    private static Set<String> full(Block b) {
        return Printed.codes(branded(b));
    }

    private static String branded(Block b) {
        return Objects.toString(b.sku(), "") + " " + Objects.toString(b.title(), "");
    }

    private static String said(Block b) {
        return b.kind() == Kind.ORDER_NO ? SupplyOrderKey.number(b.raw()) : b.raw();
    }

    /** The share of common pairs of letters, 0…1. */
    private static double alike(String a, String b) {
        Set<String> x = pairs(Printed.option(a));
        Set<String> y = pairs(Printed.option(b));
        if (x.isEmpty() || y.isEmpty()) {
            return 0;
        }
        Set<String> both = new HashSet<>(x);
        both.retainAll(y);
        return 2.0 * both.size() / (x.size() + y.size());
    }

    private static Set<String> pairs(String s) {
        Set<String> out = new HashSet<>();
        for (int i = 1; i < s.length(); i++) {
            out.add(s.substring(i - 1, i + 1));
        }
        return out;
    }

    private static boolean money(Block a, Block b) {
        return same(a.unitPrice(), b.unitPrice(), Printed::money) || same(a.lineTotal(), b.lineTotal(), Printed::money)
                || one(a) && same(a.lineTotal(), b.unitPrice(), Printed::money) || one(b) && same(a.unitPrice(), b.lineTotal(), Printed::money);
    }

    /** The price of one piece and the sum of its line are the same number, and the readers name it in two ways. */
    private static boolean one(Block b) {
        return Objects.equals(Printed.count(b.qty()), 1);
    }

    private static String name(Block b) {
        return Objects.toString(b.title(), "") + " " + Objects.toString(b.variant(), "");
    }

    /** The boxes the AI gives are approximate: they help to pair, a distance between them forbids nothing. */
    private static boolean near(Block a, Block b) {
        return a.box() != null && b.box() != null && a.box().sameRow(b.box()) >= 0.5;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static <V> boolean same(String a, String b, Function<String, V> parse) {
        if (blank(a) || blank(b)) {
            return false;
        }
        V x = parse.apply(a);
        return x != null && x.equals(parse.apply(b));
    }
}
