package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.order.domain.OrderItemChange.Kind;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The journal of an order's lines folded into what is shown under them: each current line with what stood in its
 * place before, then what left the order for good. Slips and their corrections cancel out (added and removed within
 * minutes, A → B → A), they stay only in the journal. The customer gets the net result: what they ordered and what
 * became of it, without the shop's steps in between.
 */
public final class OrderItemHistory {

    /** Added and removed this quickly, with nobody told, is a slip of the hand. */
    public static final Duration SLIP = Duration.ofMinutes(10);

    /**
     * One thing to show. {@code item} is the goods the entry names; {@code from}/{@code to} only for QUANTITY and
     * MERGED_IN; {@code source} is the change it comes from (who, when, why).
     */
    public record Entry(Kind kind, ItemSnapshot item, int from, int to, OrderItemChange source) {

        static Entry of(Kind kind, ItemSnapshot item, OrderItemChange source) {
            return new Entry(kind, item, 0, 0, source);
        }
    }

    /** Entries of one line, newest first; {@code itemId} null = the line is not in the order any more. */
    public record Group(Long itemId, List<Entry> entries) {
    }

    /**
     * @param initialTotalMinor the total before the first change; null when it cannot be told (nothing changed it, or
     *                          something besides the lines did: a discount, removals older than the journal)
     */
    public record View(List<Group> groups, Long initialTotalMinor) {
    }

    /**
     * What stood in a line's place, with its own past. {@code joined}: its units went straight into a line the order
     * already had (not into a new one, not inherited from a line that came here later).
     */
    private record Past(OrderItemChange change, Track line, boolean joined) {

        Past inherited() {
            return new Past(change, line, false);
        }
    }

    private record Gone(OrderItemChange change, Track line) {
    }

    /** One line through time. */
    private static final class Track {
        /** Not from the checkout: added later, or put in instead of something. */
        private boolean later;
        /** Set while the line counts as an addition (cleared once it is known to replace something). */
        private OrderItemChange added;
        private final List<Past> past = new ArrayList<>();
        private final List<OrderItemChange> merged = new ArrayList<>();
        private int quantityDelta;
        /** How many there were before the first change of the quantity. */
        private int quantityFrom;
        private OrderItemChange quantity;
        private ItemSnapshot firstVariant;
        private OrderItemChange variant;

        private boolean toldAdded() {
            return added != null && added.isCustomerNotified();
        }

        /** These goods are {@code earlier} again: whatever happened to them before they left is true again. */
        private void resume(Track earlier) {
            later = earlier.later;
            added = earlier.added;
            quantityFrom += earlier.quantityFrom;
            quantityDelta += earlier.quantityDelta;
            quantity = quantity == null ? earlier.quantity : quantity;
            firstVariant = earlier.firstVariant == null ? firstVariant : earlier.firstVariant;
            variant = variant == null ? earlier.variant : variant;
            merged.addAll(0, earlier.merged);
        }
    }

    private final Map<Long, Track> tracks = new LinkedHashMap<>();
    private final List<Gone> gone = new ArrayList<>();
    private final List<OrderItemChange> changes;

    private OrderItemHistory(List<OrderItemChange> changes) {
        this.changes = changes;
        changes.forEach(this::apply);
    }

    /** Everything, for the admin. {@code changes} oldest first. */
    public static View forAdmin(Order order, List<OrderItemChange> changes) {
        OrderItemHistory h = new OrderItemHistory(changes);
        List<Group> groups = new ArrayList<>();
        for (OrderItem line : order.getItems()) {
            Track t = h.tracks.remove(line.getId());
            if (t != null) {
                add(groups, line.getId(), h.adminEntries(t, line));
            }
        }
        List<Group> left = new ArrayList<>();
        for (Gone g : h.gone) {
            List<Entry> entries = pastEntries(g.line());
            entries.add(0, Entry.of(g.change().getKind(), g.change().getBefore(), g.change()));
            add(left, null, entries);
        }
        // A line that vanished without a record (the previous version deletes silently): its past is still true.
        h.tracks.values().forEach(t -> add(left, null, pastEntries(t)));
        left.sort(Comparator.comparing((Group g) -> g.entries().get(0).source().getCreatedAt()).reversed());
        groups.addAll(left);
        return new View(groups, h.initialTotal(order));
    }

    /** The net result for the customer; nothing about a sealed case prize. */
    public static View forCustomer(Order order, List<OrderItemChange> changes) {
        OrderItemHistory h = new OrderItemHistory(changes.stream()
                .filter(c -> !c.isCustomerHidden() && !c.nameless() && c.getKind() != Kind.VARIANT).toList());
        List<Group> groups = new ArrayList<>();
        for (OrderItem line : order.getItems()) {
            Track t = h.tracks.get(line.getId());
            if (t != null) {
                add(groups, line.getId(), customerEntries(t, line));
            }
        }
        for (Gone g : h.gone) {
            for (Entry e : customerGone(g)) {
                add(groups, null, List.of(e));
            }
        }
        return new View(groups, new OrderItemHistory(changes).initialTotal(order));
    }

    /** Lines added a moment ago: removing another line now most likely means «this one instead of that». */
    public static List<Long> justAdded(Order order, List<OrderItemChange> changes, Instant now) {
        OrderItemHistory h = new OrderItemHistory(changes);
        return order.getItems().stream().map(OrderItem::getId)
                .filter(id -> h.tracks.containsKey(id))
                .filter(id -> h.tracks.get(id).added != null)
                .filter(id -> h.tracks.get(id).added.getCreatedAt().isAfter(now.minus(SLIP)))
                .toList();
    }

    // ---- folding

    private void apply(OrderItemChange c) {
        switch (c.getKind()) {
            case ADDED -> added(c);
            case QUANTITY -> {
                Track t = track(c.getAfter());
                t.quantityFrom = t.quantity == null ? c.getBefore().getQuantity() : t.quantityFrom;
                t.quantityDelta += c.getAfter().getQuantity() - c.getBefore().getQuantity();
                t.quantity = c;
            }
            case VARIANT -> {
                Track t = track(c.getAfter());
                t.firstVariant = t.firstVariant == null ? c.getBefore() : t.firstVariant;
                t.variant = c;
            }
            case MERGED_IN -> track(c.getAfter()).merged.add(c);
            case REPLACED -> replaced(c);
            case REMOVED, PRIZE_SWAPPED -> removed(c);
        }
    }

    private Track track(ItemSnapshot s) {
        return tracks.computeIfAbsent(s.getItemId(), k -> new Track());
    }

    private void added(OrderItemChange c) {
        for (int i = gone.size() - 1; i >= 0; i--) {
            Gone g = gone.get(i);
            if (g.change().getKind() == Kind.REMOVED && c.getAfter().sameGoods(g.change().getBefore())) {
                // Removed and put back: as if it had never left.
                gone.remove(i);
                tracks.put(c.getAfter().getItemId(), g.line());
                return;
            }
        }
        Track t = track(c.getAfter());
        t.later = true;
        t.added = c;
    }

    private void replaced(OrderItemChange c) {
        Track old = tracks.remove(c.getBefore().getItemId());
        if (old == null) {
            old = new Track();
        }
        Track t = track(c.getAfter());
        t.later |= c.isNewLine();
        t.added = null;
        old.past.forEach(p -> t.past.add(p.inherited()));
        t.past.add(new Past(c, old, !c.isNewLine()));
        for (int i = 0; i < t.past.size(); i++) {
            Past p = t.past.get(i);
            if (c.getAfter().sameGoods(p.change().getBefore())) {
                // Back to what it was: the steps in between cancel out, but not what the customer had ordered itself
                // and lost on the way (A joined the ordered B, then the whole B became A again).
                List<Past> undone = t.past.subList(i, t.past.size());
                List<Past> lost = undone.stream().skip(1).filter(u -> !u.line().later).toList();
                undone.clear();
                t.past.replaceAll(kept -> p.line().past.stream()
                        .filter(own -> own.change() == kept.change()).findFirst().orElse(kept));
                t.past.addAll(lost);
                t.resume(p.line());
                break;
            }
        }
    }

    private void removed(OrderItemChange c) {
        Track t = tracks.remove(c.getBefore().getItemId());
        if (t == null) {
            t = new Track();
        }
        boolean slip = c.getKind() == Kind.REMOVED && t.added != null && !t.toldAdded() && !c.isCustomerNotified()
                && !t.added.getCreatedAt().plus(SLIP).isBefore(c.getCreatedAt());
        if (!slip) {
            gone.add(new Gone(c, t));
        }
    }

    // ---- showing

    private static void add(List<Group> to, Long itemId, List<Entry> entries) {
        if (!entries.isEmpty()) {
            to.add(new Group(itemId, entries));
        }
    }

    /** What stood here before, newest first. */
    private static List<Entry> pastEntries(Track t) {
        List<Entry> out = new ArrayList<>();
        t.past.forEach(p -> out.add(Entry.of(Kind.REPLACED, p.change().getBefore(), p.change())));
        Collections.reverse(out);
        return out;
    }

    private List<Entry> adminEntries(Track t, OrderItem line) {
        List<Entry> out = pastEntries(t);
        if (t.added != null) {
            out.add(Entry.of(Kind.ADDED, t.added.getAfter(), t.added));
        }
        boolean settling = t.added != null && t.quantity != null
                && t.quantity.getCreatedAt().isBefore(t.added.getCreatedAt().plus(SLIP));
        if (t.quantityDelta != 0 && !settling) {
            out.add(quantityEntry(t, line));
        }
        if (t.variant != null && !t.variant.getAfter().sameGoods(t.firstVariant)) {
            out.add(Entry.of(Kind.VARIANT, t.firstVariant, t.variant));
        }
        t.merged.forEach(m -> out.add(mergedEntry(m)));
        return out;
    }

    /** Units that came another way (a merge, a replacement joining the line) are not part of it: 1 → 2, then +3 merged. */
    private static Entry quantityEntry(Track t, OrderItem line) {
        int to = t.quantityFrom + t.quantityDelta;
        boolean tookMergedUnitsToo = to < 1;
        return tookMergedUnitsToo
                ? new Entry(Kind.QUANTITY, ItemSnapshot.of(line), line.getQuantity() - t.quantityDelta, line.getQuantity(), t.quantity)
                : new Entry(Kind.QUANTITY, ItemSnapshot.of(line), t.quantityFrom, to, t.quantity);
    }

    private static Entry mergedEntry(OrderItemChange m) {
        int from = m.getBefore() == null ? 0 : m.getBefore().getQuantity();
        return new Entry(Kind.MERGED_IN, m.getAfter(), from, m.getAfter().getQuantity(), m);
    }

    private static List<Entry> customerEntries(Track t, OrderItem line) {
        List<Entry> out = new ArrayList<>();
        List<Past> known = knownToCustomer(t);
        if (!known.isEmpty()) {
            known.forEach(p -> out.add(Entry.of(Kind.REPLACED, ordered(p.change().getBefore(), p.line()), p.change())));
        } else if (t.later) {
            OrderItemChange source = t.added != null ? t.added : t.past.get(t.past.size() - 1).change();
            out.add(Entry.of(Kind.ADDED, source.getAfter(), source));
        } else if (t.quantityDelta != 0) {
            out.add(quantityEntry(t, line));
        }
        t.merged.forEach(m -> out.add(mergedEntry(m)));
        return out;
    }

    /** Of everything that stood here: what the customer ordered; failing that, what they were told was added. */
    private static List<Past> knownToCustomer(Track t) {
        List<Past> ordered = t.past.stream().filter(p -> !p.line().later).toList();
        return !ordered.isEmpty() ? ordered : t.past.stream().filter(p -> p.line().toldAdded()).toList();
    }

    /** The line without the units that stood in for something else: those are told as that something. */
    private static ItemSnapshot ordered(ItemSnapshot goods, Track t) {
        int standIns = t.later ? 0
                : t.past.stream().filter(Past::joined).mapToInt(p -> p.change().getAfter().getQuantity()).sum();
        return standIns == 0 ? goods : goods.withQuantity(Math.max(1, goods.getQuantity() - standIns));
    }

    private static List<Entry> customerGone(Gone g) {
        OrderItemChange c = g.change();
        Track t = g.line();
        List<Entry> out = new ArrayList<>();
        if (c.getKind() == Kind.PRIZE_SWAPPED || !t.later || t.toldAdded()) {
            out.add(Entry.of(c.getKind(), ordered(c.getBefore(), t), c));
        }
        if (c.getKind() != Kind.PRIZE_SWAPPED) {
            knownToCustomer(t).forEach(p -> out.add(Entry.of(c.getKind(), ordered(p.change().getBefore(), p.line()), c)));
        }
        return out;
    }

    /** The total before the first change, if the lines alone explain the way from it to the current one. */
    private Long initialTotal(Order order) {
        Long at = null;
        for (OrderItemChange c : changes) {
            if (c.getTotalBeforeMinor() == null || (at != null && !Objects.equals(at, c.getTotalBeforeMinor()))) {
                return null;
            }
            at = c.getTotalAfterMinor();
        }
        if (at == null || at != order.getTotalMinor()) {
            return null;
        }
        long first = changes.get(0).getTotalBeforeMinor();
        return first == order.getTotalMinor() ? null : first;
    }
}
