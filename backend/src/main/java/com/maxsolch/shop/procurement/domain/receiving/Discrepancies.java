package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What of a box was put aside and what people decided about it ({@code supply_boxes.discrepancies}).
 *
 * @param prices the prices agreed to when a correction put more units of the box on the shelf
 */
public record Discrepancies(int schemaVersion, List<Item> items, List<Decision> decisions, List<LaterPrice> prices) {

    public static final Discrepancies NONE = new Discrepancies(1, List.of(), List.of(), List.of());

    /** EXTRA — more than ordered, OTHER — goods nobody ordered here, UNKNOWN — not in the catalogue, DISPUTED — two counts differ. */
    public enum Kind { EXTRA, OTHER, UNKNOWN, DISPUTED }

    /**
     * COUNTED — how many there really are, only of a disputed thing; ORDERED — these are the goods still expected; REPLACEMENT — kept
     * instead of an ordered unit; PAID — bought besides the order; SAMPLE — free; WAIT_RIGHT — the supplier sends the right one, this
     * one is not ours; RETURN — goes back; ELSEWHERE — belongs to another supply. The last three put nothing on the shelf.
     */
    public enum Action {
        COUNTED, ORDERED, REPLACEMENT, PAID, SAMPLE, WAIT_RIGHT, RETURN, ELSEWHERE;

        public boolean shelves() {
            return this == ORDERED || this == REPLACEMENT || bought();
        }

        /** Makes a purchase of its own: a line the order did not have. */
        public boolean bought() {
            return this == PAID || this == SAMPLE;
        }
    }

    /**
     * @param id      within the box
     * @param title   only of a thing that is not in the catalogue
     * @param qty     units put aside; of a disputed one — the first count
     * @param damaged of them broken
     * @param again   the second count of a disputed one
     */
    public record Item(int id, String goods, String title, Kind kind, int qty, int damaged, Integer again) {
    }

    /**
     * @param item     the thing it is about
     * @param goods    what it turned out to be; null — nothing went on the shelf
     * @param lineId   the ordered line it closes, or the new one it made
     * @param receipts what it put on the shelf
     * @param before   the price of the card before, {@code after} — what it left
     * @param undoneAt it was taken back; the record stays
     */
    public record Decision(int id, int item, Action action, int qty, int damaged, String goods, Long lineId, List<Long> receipts, Tag before, Tag after,
                           String note, long by, Instant at, Instant undoneAt) {
        public Decision {
            receipts = receipts == null ? List.of() : List.copyOf(receipts);
        }

        public boolean live() {
            return undoneAt == null;
        }
    }

    public record LaterPrice(String goods, Tag before, Tag after, Instant at) {
    }

    /** Whole and broken units nobody has decided about. */
    public record Left(int whole, int damaged) {
        public int all() {
            return whole + damaged;
        }
    }

    public Discrepancies {
        items = items == null ? List.of() : List.copyOf(items);
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        prices = prices == null ? List.of() : List.copyOf(prices);
    }

    /** @param ordered the goods of the order, received ones too */
    public static Discrepancies of(ReceiptPlan plan, BoxCounts counts, Set<String> ordered) {
        List<Item> out = new ArrayList<>();
        Map<String, BoxCounts.Counted> all = counts.goods();
        for (Row r : plan.rows()) {
            BoxCounts.Counted c = all.get(r.goods());
            if (r.state() == State.DISPUTED) {
                out.add(new Item(out.size() + 1, r.goods(), null, Kind.DISPUTED, r.counted(), c.damaged(), c.again()));
            } else if (r.extra() + r.extraDamaged() > 0) {
                Kind kind = BoxCounts.unknown(r.goods()) ? Kind.UNKNOWN : ordered.contains(r.goods()) ? Kind.EXTRA : Kind.OTHER;
                out.add(new Item(out.size() + 1, r.goods(), c.title(), kind, r.extra() + r.extraDamaged(), r.extraDamaged(), null));
            }
        }
        return new Discrepancies(1, out, List.of(), List.of());
    }

    public Optional<Item> item(int id) {
        return items.stream().filter(i -> i.id() == id).findFirst();
    }

    public Optional<Decision> decision(int id) {
        return decisions.stream().filter(d -> d.id() == id).findFirst();
    }

    public List<Decision> live(int item) {
        return decisions.stream().filter(d -> d.item() == item && d.live()).toList();
    }

    /** The number of units is known: a disputed thing has to be counted before anything is decided about it. */
    public boolean counted(Item i) {
        return i.kind() != Kind.DISPUTED || live(i.id()).stream().anyMatch(d -> d.action() == Action.COUNTED);
    }

    public Left left(Item i) {
        int all = i.qty();
        int broken = i.damaged();
        int gone = 0;
        int goneBroken = 0;
        for (Decision d : live(i.id())) {
            if (d.action() == Action.COUNTED) {
                all = d.qty();
                broken = d.damaged();
            } else {
                gone += d.qty();
                goneBroken += d.damaged();
            }
        }
        return new Left(all - broken - (gone - goneBroken), broken - goneBroken);
    }

    /** Things that still wait for a decision. */
    public int open() {
        return (int) items.stream().filter(i -> !counted(i) || left(i).all() > 0).count();
    }

    /** Units of the things that wait for a decision; a disputed thing stands for the number said first, at least one. */
    public int openUnits() {
        return items.stream().mapToInt(i -> counted(i) ? left(i).all() : Math.max(1, i.qty())).sum();
    }

    /** Numbers are never given again: a decision that was taken back keeps its own. */
    public int nextDecision() {
        return decisions.size() + 1;
    }

    public Discrepancies with(Decision d) {
        List<Decision> all = new ArrayList<>(decisions);
        all.add(d);
        return new Discrepancies(schemaVersion, items, all, prices);
    }

    public Discrepancies with(LaterPrice p) {
        List<LaterPrice> all = new ArrayList<>(prices);
        all.add(p);
        return new Discrepancies(schemaVersion, items, decisions, all);
    }

    public Discrepancies undone(int decision, Instant now) {
        return new Discrepancies(schemaVersion, items, decisions.stream().map(d -> d.id() != decision ? d
                : new Decision(d.id(), d.item(), d.action(), d.qty(), d.damaged(), d.goods(), d.lineId(), d.receipts(), d.before(), d.after(), d.note(), d.by(),
                d.at(), now)).toList(), prices);
    }
}
