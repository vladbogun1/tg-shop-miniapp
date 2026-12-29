package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.LineParts;
import com.maxsolch.shop.procurement.domain.evidence.Proof;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * «Разделить позицию»: the units of one line go different ways — to different cards while the order is checked, to different supplies when it
 * is fixed. In the check it is one more word of a person, so the parts are made anew by every review; in a fixed order the line stays
 * as it was bought and its parts are lines of their own. Both ways the parts cost exactly what the line did.
 */
@Service
public class SupplySplitting {

    /** What a person said about the goods of the line is true for every part until said otherwise. */
    private static final List<Field> COMMON = List.of(Field.NAME, Field.MODEL, Field.COLOR, Field.MARKING, Field.PRODUCT, Field.PRODUCT_REASON,
            Field.CARD, Field.VARIANT);

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyEdits edits;
    private final SupplyLineRepository lines;
    private final SupplyRegrouping regrouping;
    private final SupplyJson json;
    private final Clock clock;

    public SupplySplitting(SupplyCommands commands, SupplyAccess access, SupplyEdits edits, SupplyLineRepository lines, SupplyRegrouping regrouping,
                           SupplyJson json, Clock clock) {
        this.commands = commands;
        this.access = access;
        this.edits = edits;
        this.lines = lines;
        this.regrouping = regrouping;
        this.json = json;
        this.clock = clock;
    }

    /** @param parts how many units go to each */
    public SupplyMutation split(long id, UUID key, Long version, long lineId, List<Integer> parts) {
        List<Integer> asked = parts == null ? List.of() : new ArrayList<>(parts);
        return commands.run(id, new Command(key, version, "SPLIT", Arrays.asList(lineId, asked)), s -> {
            access.requireChange(s);
            SupplyLine l = line(s, lineId);
            if (l.getState() != SupplyLine.State.ACTIVE || l.getQtyOrdered() == null) {
                throw new DomainException.Conflict(SupplyError.OPEN_QUESTIONS);
            }
            if (!LineParts.fit(asked, l.getQtyOrdered())) {
                throw new DomainException.BadRequest(SupplyError.TOTAL_CHANGED);
            }
            if (s.getPhase().draft()) {
                return edits.apply(s, details(s), SupplyChange.said(divide(details(s), l, asked)));
            }
            regrouping.requireFree(s, List.of(l));
            divide(l, asked);
            return Outcome.of(SupplyChange.note(l.getId() + ": " + LineParts.text(asked)));
        });
    }

    /** @param lineId any of the parts */
    public SupplyMutation join(long id, UUID key, Long version, long lineId) {
        return commands.run(id, new Command(key, version, "JOIN", lineId), s -> {
            access.requireChange(s);
            SupplyLine l = line(s, lineId);
            if (s.getPhase().draft()) {
                if (!LineParts.part(l.getSourceKey())) {
                    throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
                }
                SupplyDetails d = details(s);
                List<Said> said = new ArrayList<>();
                SupplyEdits.say(said, d, LineParts.whole(l.getSourceKey()), Field.SPLIT, null);
                return edits.apply(s, d, SupplyChange.said(said));
            }
            SupplyLine whole = l.getParentId() == null || l.getState() != SupplyLine.State.ACTIVE ? null : lines.findById(l.getParentId()).orElseThrow();
            if (whole == null || whole.getSupplyId() != s.getId()) {
                throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
            }
            List<SupplyLine> parts = lines.findByParentIdOrderById(whole.getId()).stream().filter(p -> p.getState() != SupplyLine.State.CANCELLED).toList();
            regrouping.requireFree(s, parts);
            requireSamePrice(whole, parts);
            Instant now = clock.instant();
            parts.forEach(p -> p.cancelled(now));
            whole.wholeAgain(now);
            return Outcome.of(SupplyChange.note(String.valueOf(whole.getId())));
        });
    }

    /** The purchase of a part was corrected: the whole line would bring the old one back. */
    static void requireSamePrice(SupplyLine whole, List<SupplyLine> parts) {
        boolean known = parts.stream().allMatch(p -> p.getNetFxMinor() != null);
        if (!Objects.equals(whole.getNetFxMinor(), known ? (Long) parts.stream().mapToLong(SupplyLine::getNetFxMinor).sum() : null)) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
    }

    private List<Said> divide(SupplyDetails d, SupplyLine l, List<Integer> parts) {
        String line = l.getSourceKey();
        if (LineParts.part(line)) {
            throw new DomainException.Conflict(SupplyError.LINE_SPLIT);
        }
        LineProof proof = json.read(l.getProof(), LineProof.class);
        Set<Proof.Status> open = Set.of(Proof.Status.QUESTION, Proof.Status.BLOCKED);
        if (l.getGrossFxMinor() == null || open.contains(proof.proofs().get(Field.QTY).status()) || open.contains(proof.proofs().get(Field.UNIT).status())) {
            throw new DomainException.Conflict(SupplyError.OPEN_QUESTIONS);
        }
        List<Said> said = new ArrayList<>();
        // who divides the number has looked at it
        SupplyEdits.say(said, d, line, Field.QTY, new Fact(l.getQtyOrdered().toString(), json.read(l.getFacts(), LineBasis.class).basis().get(Field.QTY)));
        SupplyEdits.say(said, d, line, Field.SPLIT, new Fact(LineParts.text(parts), LineParts.basis(l.getQtyOrdered())));
        Facts all = d.said();
        for (int no = 1; no <= parts.size(); no++) {
            for (Field f : COMMON) {
                SupplyEdits.say(said, d, LineParts.key(line, no), f, all.said(line, f));
            }
        }
        return said;
    }

    private void divide(SupplyLine l, List<Integer> parts) {
        Instant now = clock.instant();
        // the parts of an earlier division stay in the history, also when they went to another supply and came back
        int no = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(l.getSupplyId()).stream().filter(p -> p.getDocumentId() == l.getDocumentId())
                .mapToInt(p -> LineParts.no(l.getSourceKey(), p.getSourceKey())).max().orElse(0);
        int from = 1;
        for (int count : parts) {
            lines.save(l.part(l.getSupplyId(), l.getDocumentId(), LineParts.key(l.getSourceKey(), ++no), from, count, now));
            from += count;
        }
        l.divided(now);
    }

    private SupplyLine line(Supply s, long id) {
        return lines.findById(id).filter(l -> l.getSupplyId() == s.getId()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
