package com.maxsolch.shop.procurement.domain.evidence;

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
    private static final Pattern PIECES = Pattern.compile("(\\d{1,4})\\s*(?:товар|шт|件|items?\\b|pcs)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Adverts() {
    }

    /** Keys of the unread places that are only an advert. */
    static Set<String> under(Stitch.Document doc, int pieces) {
        if (!printed(doc.heads()).equals(Set.of(pieces))) {
            return Set.of();
        }
        return doc.holes().stream().filter(h -> BELOW.equals(h.reason()) && Printed.currency(h.raw()) == null)
                .map(Hole::key).collect(Collectors.toSet());
    }

    private static Set<Integer> printed(List<Row> heads) {
        Set<Integer> out = new HashSet<>();
        for (Row r : heads) {
            Matcher m = PIECES.matcher(Objects.toString(r.raw(), ""));
            if (SAYS.contains(r.kind()) && m.find()) {
                out.add(Integer.valueOf(m.group(1)));
            }
        }
        return out;
    }

    /** Whether the place is under the only sum of the whole picture and nothing there says that another order begins. */
    static boolean below(Reading.Unread u, List<Row> page) {
        List<Row> sums = page.stream().filter(r -> SUMS.contains(r.kind())).toList();
        if (!"POSSIBLE_ITEM".equals(u.reason()) || u.box() == null || sums.size() != 1 || sums.getFirst().box() == null) {
            return false;
        }
        Reading.Box sum = sums.getFirst().box();
        return u.box().top() >= sum.bottom()
                && page.stream().filter(r -> ORDER.contains(r.kind())).allMatch(r -> r.box() != null && r.box().bottom() <= sum.bottom());
    }
}
