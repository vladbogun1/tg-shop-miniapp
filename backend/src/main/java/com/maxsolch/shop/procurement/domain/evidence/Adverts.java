package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Total;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Marketplaces show other goods under a finished order. They are no part of it when the order itself says how many pieces it
 * has, all of them were read, and they meet its total. Whoever asks must check the total.
 */
final class Adverts {

    private static final Set<Kind> SAYS = EnumSet.of(Kind.ITEM_COUNT, Kind.TOTAL, Kind.SUBTOTAL);
    private static final Set<Kind> SUMS = EnumSet.of(Kind.TOTAL, Kind.SUBTOTAL);
    private static final Set<Kind> ORDER = EnumSet.of(Kind.SELLER, Kind.ORDER_NO, Kind.DATE, Kind.ITEM_COUNT, Kind.ITEM);
    /** The reason of a place that may be an advert. */
    static final String BELOW = "BELOW_TOTAL";
    /** The reason of a number that may be of the page and not of the order. */
    static final String LOOSE = "LOOSE_NUMBER";
    /** Of the 1000 of a picture's height; the readers place one line up to 70 apart. */
    private static final int FAR = 100;
    private static final Pattern PIECES = Pattern.compile("(\\d{1,4})\\s*(?:товар|шт|件|items?\\b|pcs)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Adverts() {
    }

    /** Keys of the unread places that are no part of the order. */
    static Set<String> under(Stitch.Document doc, int pieces, Total met) {
        if (!printed(doc.heads()).equals(Set.of(pieces))) {
            return Set.of();
        }
        return doc.holes().stream().filter(h -> met == Total.EXACT && (BELOW.equals(h.reason()) || LOOSE.equals(h.reason())) && Printed.currency(h.raw()) == null
                        || (met == Total.EXACT || met == Total.ROUNDED) && emptyEdge(h, doc)).map(Hole::key).collect(Collectors.toSet());
    }

    /** A strip at the edge of the picture, outside of all the goods, where the reader himself saw nothing to write down. */
    private static boolean emptyEdge(Hole h, Stitch.Document doc) {
        if (!"CUT".equals(h.reason()) || h.box() == null || h.raw() != null && !h.raw().isBlank()) {
            return false;
        }
        List<Row> goods = doc.items().stream().flatMap(i -> i.rows().stream()).filter(r -> h.pageId().equals(r.pageId())).toList();
        return !goods.isEmpty() && goods.stream().allMatch(r -> r.box() != null && (h.box().bottom() <= r.box().top() || h.box().top() >= r.box().bottom()));
    }

    static Set<Integer> printed(List<Row> heads) {
        Set<Integer> out = new HashSet<>();
        for (Row r : heads) {
            Matcher m = PIECES.matcher(Objects.toString(r.raw(), ""));
            if (SAYS.contains(r.kind()) && m.find()) {
                out.add(Integer.valueOf(m.group(1)));
            }
        }
        return out;
    }

    /**
     * Why the place is asked about. On a picture with one order only, goods may be an advert when they are under its sum, and a number
     * far below all the goods may be of the page itself (the badge of the cart). A number next to goods is always asked about.
     */
    static String reason(Reading.Unread u, List<Row> page) {
        List<Row> sums = page.stream().filter(r -> SUMS.contains(r.kind())).toList();
        if (u.box() == null || sums.size() != 1 || sums.getFirst().box() == null) {
            return u.reason();
        }
        Reading.Box sum = sums.getFirst().box();
        if (page.stream().filter(r -> ORDER.contains(r.kind())).anyMatch(r -> r.box() == null || r.box().bottom() > sum.bottom())) {
            return u.reason();
        }
        if ("POSSIBLE_QUANTITY".equals(u.reason())) {
            return page.stream().filter(r -> r.kind() == Kind.ITEM).allMatch(r -> u.box().top() >= r.box().bottom() + FAR) ? LOOSE : u.reason();
        }
        return "POSSIBLE_ITEM".equals(u.reason()) && u.box().top() >= sum.bottom() ? BELOW : u.reason();
    }
}
