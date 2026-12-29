package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyViews.SupplyRestart;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyChange.Typed;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplyEventStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * A check begun anew, as a change of the draft: everything people said is taken away at once. The event of it therefore holds the whole
 * former check, and there is no other copy of it.
 */
@Component
class SupplyRestarts {

    static final String RESTART = "RESTART";
    static final String BACK = "RESTART_BACK";
    /** After these the former check speaks of an order that is no longer the same. */
    private static final List<String> TURNS = List.of(RESTART, BACK, "FIX", "MERGE", "MERGE_UNDO", "TRANSFER", "TRANSFER_UNDO");

    private final SupplyEventStore events;
    private final SupplyJson json;

    SupplyRestarts(SupplyEventStore events, SupplyJson json) {
        this.events = events;
        this.json = json;
    }

    /** null — not a draft. */
    SupplyRestart of(Supply s, SupplyDetails d, List<SupplyDocument> docs, boolean finance) {
        if (!s.getPhase().draft()) {
            return null;
        }
        SupplyChange clean = clean(d, finance);
        return new SupplyRestart(pictured(d, docs), clean.reversible(), clean.lines().size(), former(s.getId(), d, finance).isPresent());
    }

    /** There is something to begin from. */
    boolean pictured(SupplyDetails d, List<SupplyDocument> docs) {
        return docs.stream().anyMatch(x -> d.said().said(Facts.upload(x.getId()), Field.UPLOAD) == null
                && !json.read(x.getFileManifest(), SupplyPages.class).pages().isEmpty());
    }

    SupplyChange clean(SupplyDetails d, boolean finance) {
        return turn(d, Map.of(), List.of(), finance);
    }

    /** What brings back the check that was before the last beginning; empty — there is none, or it tells what we pay. */
    Optional<SupplyChange> former(long id, SupplyDetails d, boolean finance) {
        return events.last(id, TURNS).filter(e -> RESTART.equals(e.type())).map(e -> json.read(e.after(), SupplyChange.class))
                .filter(c -> finance || !c.money()).map(c -> {
                    Map<String, Fact> facts = new HashMap<>();
                    c.said().forEach(x -> facts.put(Facts.key(x.scope(), x.field()), x.before()));
                    // prices that were left alone then are left alone now
                    return turn(d, facts, c.lines().stream().map(Typed::before).toList(), c.money());
                }).filter(SupplyChange::reversible);
    }

    /** From what is said now to exactly this. */
    private static SupplyChange turn(SupplyDetails d, Map<String, Fact> facts, List<TypedLine> typed, boolean money) {
        List<Said> said = new ArrayList<>();
        TreeSet<String> places = new TreeSet<>(d.facts().keySet());
        places.addAll(facts.keySet());
        for (String k : places) {
            int bar = k.lastIndexOf('|');
            Field f = Field.valueOf(k.substring(bar + 1));
            if (!stays(f, money) && !Objects.equals(d.facts().get(k), facts.get(k))) {
                said.add(new Said(k.substring(0, bar), f, d.facts().get(k), facts.get(k)));
            }
        }
        List<Typed> lines = Stream.concat(d.typed().stream().filter(t -> !typed.contains(t)).map(t -> new Typed(t, null)),
                typed.stream().filter(t -> !d.typed().contains(t)).map(t -> new Typed(null, t))).toList();
        return new SupplyChange(1, said, lines, null, null, null);
    }

    /** The name of the supply and the pictures left out are not a check of the goods: pictures that came back would double them. */
    private static boolean stays(Field f, boolean money) {
        return f == Field.TITLE || f == Field.UPLOAD || f.money() && !money;
    }
}
