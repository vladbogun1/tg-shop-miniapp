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
    private static final Pattern PIECES = Pattern.compile("(\\d{1,4})\\s*(?:товар|шт|件|items?\\b|pcs)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Adverts() {
    }

    /** Keys of the unread places that are only an advert. */
    static Set<String> under(Stitch.Document doc, int pieces) {
        if (!printed(doc.heads()).equals(Set.of(pieces))) {
            return Set.of();
        }
        return doc.holes().stream().filter(h -> "POSSIBLE_ITEM".equals(h.reason()) && Printed.currency(h.raw()) == null && below(h, doc))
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

    /** Under the total of its own picture, where no goods of the order are. */
    private static boolean below(Hole h, Stitch.Document doc) {
        List<Row> totals = doc.heads().stream().filter(r -> r.kind() == Kind.TOTAL && r.pageId().equals(h.pageId())).toList();
        return h.box() != null && !totals.isEmpty() && totals.stream().allMatch(t -> t.box() != null && h.box().top() >= t.box().bottom())
                && doc.items().stream().flatMap(i -> i.rows().stream()).filter(r -> r.pageId().equals(h.pageId()))
                .allMatch(r -> r.box() != null && r.box().bottom() <= h.box().top());
    }
}
