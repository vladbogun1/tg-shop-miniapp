package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * An order is in the currency its goods are priced in. Every reading has a say: one that saw «₴» against one that saw «$» is a question
 * and not a choice of the first. A sum in another currency (paid by a foreign card, a delivery billed apart) takes no part in the arithmetic.
 *
 * @param code   null — to be asked
 * @param said   a person said it
 * @param seen   the signs at the goods, or at the other sums when the goods have none
 * @param totals printed in another currency
 */
record OrderCurrency(String code, boolean said, Set<String> seen, List<Row> totals) {

    /** The reason of a place with a sum in another currency. */
    static final String OTHER = "OTHER_CURRENCY";

    static OrderCurrency of(Stitch.Document doc, Facts facts) {
        String typed = facts.get(doc.key(), Field.CURRENCY, null);
        Set<String> seen = new TreeSet<>();
        doc.items().forEach(i -> i.rows().forEach(r -> seen.addAll(signs(r, List.of(r.unit(), r.total())))));
        if (seen.isEmpty()) {
            doc.heads().forEach(r -> seen.addAll(signs(r, List.of(r.amount(), Seen.of(r.raw(), null, null)))));
        }
        String code = typed != null ? typed : seen.size() == 1 ? seen.iterator().next() : null;
        return new OrderCurrency(code, typed != null, seen, code == null ? List.of() : doc.heads().stream().filter(r -> r.kind() == Kind.TOTAL && foreign(r, code)).toList());
    }

    /** The order without the sums in other currencies: a charge or a discount among them is a place to ask about. */
    Stitch.Document own(Stitch.Document doc) {
        List<Row> others = code == null ? List.of() : doc.heads().stream().filter(r -> foreign(r, code)).toList();
        if (others.isEmpty()) {
            return doc;
        }
        List<Hole> holes = new ArrayList<>(doc.holes());
        others.stream().filter(r -> r.kind().charges() || r.kind().takesOff()).forEach(r -> holes.add(new Hole(r.pageId(), r.box(), r.raw(), OTHER)));
        return new Stitch.Document(doc.key(), doc.heads().stream().filter(r -> !others.contains(r)).toList(), doc.items(), doc.seams(), holes);
    }

    String noTotal() {
        return totals.isEmpty() ? "Итог заказа не нашёлся." : "Итог напечатан в другой валюте: " + totals.getFirst().raw() + ".";
    }

    private static boolean foreign(Row r, String code) {
        Set<String> signs = r.amount().empty() ? Set.of() : signs(r, List.of(r.amount()));
        return !signs.isEmpty() && !signs.contains(code);
    }

    /** The signs next to the numbers; what the readers named apart — when there are none. */
    private static Set<String> signs(Row r, List<Seen> numbers) {
        Set<String> out = new TreeSet<>();
        numbers.forEach(s -> out.addAll(s.values(Printed::currency)));
        return withNamed(out, r.currency());
    }

    private static Set<String> withNamed(Set<String> signs, Seen named) {
        signs.addAll(named.values(Printed::currency));
        return signs;
    }
}
