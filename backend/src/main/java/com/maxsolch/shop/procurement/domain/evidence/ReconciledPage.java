package com.maxsolch.shop.procurement.domain.evidence;

import java.util.List;
import java.util.Objects;

/** A picture after its readings were laid over one another: every block once, every value with all its readings. */
public record ReconciledPage(String pageId, List<Row> rows, List<Hole> holes) {

    public ReconciledPage {
        rows = List.copyOf(rows);
        holes = List.copyOf(holes);
    }

    /** A name without a number is one place to ask about, not a line of the order with a question for each of its numbers. */
    ReconciledPage withoutNames() {
        List<Row> names = rows.stream().filter(Row::nameOnly).toList();
        if (names.isEmpty() || rows.stream().noneMatch(r -> r.item() && !r.nameOnly())) {
            return this;
        }
        List<Hole> asked = new java.util.ArrayList<>(holes);
        names.stream().map(Row::place).filter(h -> asked.stream().noneMatch(x -> x.key().equals(h.key()))).forEach(asked::add);
        return new ReconciledPage(pageId, rows.stream().filter(r -> !names.contains(r)).toList(), asked);
    }

    /**
     * @param key      stays the same while the first two readings do: answers and saved lines refer to it
     * @param one      only one of the two readings has the block
     * @param disputed another way to lay the readings over one another is almost as good
     */
    public record Row(String key, String pageId, Reading.Kind kind, Reading.Box box, String raw, Seen title, String titleRu,
                      Seen variant, String variantRu, Seen sku, Seen qty, Seen setSize, Seen unit, Seen total, Seen amount,
                      Seen currency, String scope, Boolean included, boolean cutTop, boolean cutBottom, boolean one,
                      boolean disputed, boolean looked) {

        boolean item() {
            return kind == Reading.Kind.ITEM;
        }

        Row as(Reading.Kind other) {
            return new Row(key, pageId, other, box, raw, title, titleRu, variant, variantRu, sku, qty, setSize, unit, total, amount,
                    currency, scope, included, cutTop, cutBottom, one, disputed, looked);
        }

        /**
         * Only a name, seen by one of the readers: more likely a notice of the shop than goods. A name cut by the edge may go on at the
         * next picture; an edge where not even a name is seen has nothing to go on with.
         */
        boolean nameOnly() {
            return item() && (title.empty() || !cutTop && !cutBottom) && !(title.by().containsKey(Seen.Source.A) && title.by().containsKey(Seen.Source.B))
                    && variant.empty() && sku.empty() && qty.empty() && unit.empty() && total.empty();
        }

        /** Neither how many nor for how much. */
        boolean noNumbers() {
            return item() && sku.empty() && qty.empty() && unit.empty() && total.empty();
        }

        /** This reader saw the row. */
        boolean by(Seen.Source reader) {
            return java.util.stream.Stream.of(title, variant, qty, unit, total).anyMatch(s -> s.by().containsKey(reader));
        }

        Hole place() {
            return new Hole(pageId, box, raw, "POSSIBLE_ITEM");
        }

        /** What decides the money or the goods is read differently: worth one closer look. */
        boolean unsure() {
            return one || disputed || qty.conflict(Printed::count) || unit.conflict(Printed::money) || total.conflict(Printed::money)
                    || amount.conflict(Printed::money) || variant.conflict(Printed::option) || title.conflict(Printed::codes)
                    || (item() && (qty.empty() || (unit.empty() && total.empty())));
        }
    }

    /** A place where something of the document may be and nobody read it. */
    public record Hole(String pageId, Reading.Box box, String raw, String reason) {

        /** The line a person said is there: nothing of it is read, so everything is asked about. */
        Row line() {
            Seen none = Seen.NOTHING;
            return new Row(key(), pageId, Reading.Kind.ITEM, box, raw, none, null, none, null, none, none, none, none, none, none, none, null, null,
                    false, false, true, false, true);
        }

        String key() {
            return Fingerprint.of(pageId, box, Objects.toString(raw, "")).substring(0, 12);
        }
    }
}
