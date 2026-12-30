package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Total;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.Seen.Source;
import com.maxsolch.shop.procurement.domain.evidence.Stitch.Item;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Goods that may be missing from the list or be in it twice. Nothing is added or dropped here: a person is asked. */
final class LostGoods {

    /** The order says another number of pieces than was read. */
    static final String COUNT = "COUNT_DIFFERS";
    /** One reader saw goods the other did not, and the other way round, on one picture. */
    static final String TWICE = "SEEN_APART";

    private LostGoods() {
    }

    /**
     * A name with neither a number nor a price among the goods that have them (a parcel, the next order at the edge) is one place to
     * ask about, not a line with a question for each of its numbers.
     */
    static Stitch.Document named(Stitch.Document d) {
        List<Item> names = d.items().stream().filter(i -> i.rows().stream().allMatch(Row::noNumbers) && i.row().pageId() != null)
                .filter(i -> d.seams().stream().noneMatch(s -> s.above().stream().anyMatch(i.rows()::contains) || s.below().stream().anyMatch(i.rows()::contains))).toList();
        if (names.isEmpty() || names.size() == d.items().size()) {
            return d;
        }
        List<Hole> holes = new ArrayList<>(d.holes());
        names.stream().map(i -> i.row().place()).filter(h -> holes.stream().noneMatch(x -> x.key().equals(h.key()))).forEach(holes::add);
        return new Stitch.Document(d.key(), d.heads(), d.items().stream().filter(i -> !names.contains(i)).toList(), d.seams(), holes);
    }

    /** The number is of the goods on its own picture: the other pictures are other orders, or their numbers are not seen. */
    private static boolean ofItsPicture(Stitch.Document doc, int count) {
        List<Row> goods = doc.items().stream().flatMap(i -> i.rows().stream()).toList();
        return doc.heads().stream().filter(r -> !Adverts.printed(List.of(r)).isEmpty())
                .allMatch(r -> OrdersByTotal.pieces(goods.stream().filter(g -> r.pageId().equals(g.pageId())).toList()) == count);
    }

    /** @param pieces 0 — not known yet */
    static List<Hole> doubts(Stitch.Document doc, int pieces, Set<String> skipped, Total met) {
        List<Hole> out = new ArrayList<>();
        List<Item> bought = doc.items().stream().filter(i -> !skipped.contains(i.key())).toList();
        // the sum of a line says nothing of how many there are in it
        if (met == Total.EXACT && bought.stream().noneMatch(i -> i.row().unit().empty())) {
            return List.of();
        }
        Set<Integer> printed = Adverts.printed(doc.heads());
        // some shops count the positions and not the pieces
        if (pieces > 0 && printed.size() == 1 && !printed.contains(pieces) && !printed.contains(bought.size()) && !ofItsPicture(doc, printed.iterator().next())) {
            doc.heads().stream().filter(r -> r.kind() == Kind.ITEM_COUNT || r.kind() == Kind.TOTAL || r.kind() == Kind.SUBTOTAL).findFirst()
                    .ifPresent(r -> out.add(new Hole(r.pageId(), r.box(), printed.iterator().next() + " / " + pieces, COUNT)));
        }
        if (met == Total.EXACT) {
            return out;
        }
        List<Row> alone = bought.stream().filter(i -> i.rows().size() == 1).map(Item::row).toList();
        alone.stream().filter(b -> b.by(Source.B) && !b.by(Source.A))
                .filter(b -> alone.stream().anyMatch(a -> a.by(Source.A) && !a.by(Source.B) && a.pageId().equals(b.pageId())))
                .forEach(b -> out.add(new Hole(b.pageId(), b.box(), b.raw(), TWICE)));
        return out;
    }
}
