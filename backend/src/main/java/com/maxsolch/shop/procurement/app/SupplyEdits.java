package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCards;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyChange.Typed;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.LineParts;
import com.maxsolch.shop.procurement.domain.evidence.Proof;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyEventStore;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * What a person says about a supply: an edit of one field, an answer to a question, a line added by hand — and the taking back of
 * any of them. All of it is kept as facts; the lines and the sums are made anew from them by the review.
 */
@Service
public class SupplyEdits {

    /**
     * @param targetId the document or the line; of a rate — the currency; null — the supply
     * @param value    empty — take the word back: what was read counts again
     * @param expected the value the person saw
     */
    public record EditCommand(SupplyEdit field, String targetId, String value, String expected) {
    }

    /** @param fingerprint of the question as it was shown */
    public record AnswerCommand(String questionId, String fingerprint, String answer) {
    }

    /** @param documentId the order it belongs to; null — an order of its own */
    public record NewLine(String documentId, String title, String variant, String qty, String unitPrice, String product) {
    }

    private record Place(String scope, String basis, String now, SupplyLine line) {
    }

    /** What the paper says about a line; its parts have only a share of it. */
    private static final java.util.Set<SupplyEdit> WHOLE_LINE = java.util.EnumSet.of(SupplyEdit.STATE, SupplyEdit.QTY, SupplyEdit.UNIT);

    private final SupplyCommands commands;
    private final SupplyReview review;
    private final SupplyProjection projection;
    private final SupplyAccess access;
    private final SupplyFields fields;
    private final SupplyJson json;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final SupplyEventStore events;
    private final SupplierRepository suppliers;
    private final ProcurementCatalog catalog;
    private final SupplyCardValues cards;
    private final CurrentActor actor;

    public SupplyEdits(SupplyCommands commands, SupplyReview review, SupplyProjection projection, SupplyAccess access, SupplyFields fields,
                       SupplyJson json, SupplyDocumentRepository documents, SupplyLineRepository lines, SupplyEventStore events,
                       SupplierRepository suppliers, ProcurementCatalog catalog, SupplyCardValues cards, CurrentActor actor) {
        this.commands = commands;
        this.review = review;
        this.projection = projection;
        this.access = access;
        this.fields = fields;
        this.json = json;
        this.documents = documents;
        this.lines = lines;
        this.events = events;
        this.suppliers = suppliers;
        this.catalog = catalog;
        this.cards = cards;
        this.actor = actor;
    }

    public SupplyMutation edit(long id, UUID key, Long version, EditCommand c) {
        if (c.field() == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return commands.run(id, new Command(key, version, "EDIT", c), s -> {
            allow(s, List.of(c.field().field()));
            String value = clean(c.field(), c.value());
            SupplyDetails d = details(s);
            Place p = place(s, d, c);
            joins(c.field(), value, p, d);
            if (!Objects.requireNonNullElse(c.expected(), "").equals(p.now)) {
                throw new DomainException.Conflict(SupplyError.VALUE_CHANGED).withDetails(Map.of("current", p.now));
            }
            List<Said> said = new ArrayList<>();
            say(said, d, p.scope, c.field().field(), value == null ? null : new Fact(value, p.basis));
            if (c.field() == SupplyEdit.NAME && value != null) {
                looked(said, d, p.line);
            }
            return apply(s, d, SupplyChange.said(said));
        });
    }

    public SupplyMutation answer(long id, UUID key, Long version, AnswerCommand c) {
        return commands.run(id, new Command(key, version, "ANSWER", c), s -> {
            SupplyDetails d = details(s);
            Question q = d.questions().stream().filter(x -> x.id().equals(c.questionId()) && Objects.equals(x.basis(), c.fingerprint())).findFirst()
                    .orElseThrow(() -> new DomainException.Conflict(SupplyError.QUESTION_STALE));
            allow(s, List.of(q.field()));
            List<Said> said = new ArrayList<>();
            say(said, d, q.scope(), q.field(), new Fact(answer(q, c.answer()), q.basis()));
            return apply(s, d, SupplyChange.said(said));
        });
    }

    /** Asks again everything that was put aside; what we pay for — only those who may see it. */
    public SupplyMutation askAgain(long id, UUID key, Long version) {
        return commands.run(id, new Command(key, version, "ASK_AGAIN", null), s -> {
            access.requireDraft(s);
            SupplyDetails d = details(s);
            List<Said> said = new ArrayList<>();
            d.said().aside().stream().filter(a -> access.finance() || !a.field().money()).forEach(a -> say(said, d, a.scope(), a.field(), null));
            return apply(s, d, SupplyChange.said(said));
        });
    }

    public SupplyMutation addLine(long id, UUID key, Long version, NewLine l) {
        return commands.run(id, new Command(key, version, "ADD_LINE", l), s -> {
            access.requireDraft(s);
            return add(s, l, key);
        });
    }

    /** Takes back what an event did, unless somebody has already changed it further. */
    public SupplyMutation undo(long id, UUID key, Long version, long eventId) {
        return commands.run(id, new Command(key, version, "UNDO", eventId), s -> {
            SupplyChange done = events.one(id, eventId).map(e -> json.read(e.after(), SupplyChange.class)).filter(SupplyChange::reversible)
                    .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            allow(s, done.lines().isEmpty() ? done.said().stream().map(Said::field).toList() : List.of(Field.STATE));
            if (done.money()) {
                access.requireFinance();
            }
            SupplyDetails d = details(s);
            boolean same = done.said().stream().allMatch(x -> Objects.equals(d.said().said(x.scope(), x.field()), x.after()))
                    && done.lines().stream().allMatch(x -> x.after() == null || d.typed().contains(x.after()));
            if (!same) {
                throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
            }
            return apply(s, d, done.back());
        });
    }

    /** The caller holds the lock and has checked the rights. The key of the command names the line: a repeat adds nothing. */
    Outcome add(Supply s, NewLine l, UUID key) {
        String title = SupplyEdit.TITLE.clean(l.title());
        String qty = SupplyEdit.QTY.clean(l.qty());
        if (qty == null) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
        String unit = clean(SupplyEdit.UNIT, l.unitPrice());
        String variant = clean(SupplyEdit.MARKING, l.variant());
        String product = clean(SupplyEdit.PRODUCT, l.product());
        if (title == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        if (unit != null) {
            access.requireFinance();
        }
        String line = "m-" + key;
        String document = l.documentId() == null ? null : order(s, l.documentId()).key();
        List<Said> said = new ArrayList<>();
        SupplyDetails d = details(s);
        say(said, d, line, Field.QTY, new Fact(qty, null));
        say(said, d, line, Field.NAME, new Fact("LOOKED", null));
        say(said, d, line, Field.UNIT, unit == null ? null : new Fact(unit, null));
        say(said, d, line, Field.PRODUCT, product == null ? null : new Fact(product, null));
        return apply(s, d, new SupplyChange(1, said, List.of(new Typed(null, new TypedLine(line, document, title, variant))), null, null, null));
    }

    /** The caller has checked the rights. */
    Outcome apply(Supply s, SupplyDetails d, SupplyChange change) {
        if (!change.reversible()) {
            return Outcome.same();
        }
        Map<String, Fact> facts = new HashMap<>();
        change.said().forEach(x -> facts.put(Facts.key(x.scope(), x.field()), x.after()));
        List<TypedLine> typed = new ArrayList<>(d.typed());
        change.lines().forEach(x -> {
            typed.remove(x.before());
            if (x.after() != null) {
                typed.add(x.after());
            }
        });
        SupplyDetails next = d.with(facts).typed(typed);
        if (s.getPhase().draft()) {
            review.run(s, next);
            prepare(s, d.cards());
        } else {
            projection.headline(s, next, null, s.getSupplierId());
        }
        return Outcome.of(change);
    }

    /** «Такого товара у нас нет»: the AI begins the new card at once, while the person goes on. */
    private void prepare(Supply s, SupplyCards before) {
        SupplyDetails d = details(s);
        SupplyCards next = d.cards().askNew(before, actor.userId());
        if (!next.equals(d.cards())) {
            projection.headline(s, d.cards(next), null, s.getSupplierId());
        }
    }

    static void say(List<Said> out, SupplyDetails d, String scope, Field f, Fact next) {
        Fact before = d.said().said(scope, f);
        if (!Objects.equals(before, next)) {
            out.add(new Said(scope, f, before, next));
        }
    }

    /** One look at the whole line speaks for every number the readings agree about; a price only of those who may see it. */
    private void looked(List<Said> out, SupplyDetails d, SupplyLine l) {
        LineProof p = json.read(l.getProof(), LineProof.class);
        LineBasis b = json.read(l.getFacts(), LineBasis.class);
        String numbers = LineParts.whole(l.getSourceKey());
        if (l.getQtyOrdered() != null && agreed(p, Field.QTY) && !LineParts.part(l.getSourceKey())) {
            say(out, d, numbers, Field.QTY, new Fact(l.getQtyOrdered().toString(), b.basis().get(Field.QTY)));
        }
        if (l.getUnitFxMinor() != null && agreed(p, Field.UNIT) && access.finance()) {
            say(out, d, numbers, Field.UNIT, new Fact(SupplyFields.money(l.getUnitFxMinor()), b.basis().get(Field.UNIT)));
        }
    }

    private static boolean agreed(LineProof p, Field f) {
        return p.proofs().get(f) != null && p.proofs().get(f).status() == Proof.Status.UNCONFIRMED;
    }

    private void allow(Supply s, List<Field> changed) {
        access.requireChange(s);
        if (changed.stream().anyMatch(Field::money)) {
            access.requireFinance();
        }
        if (s.getPhase().draft()) {
            return;
        }
        boolean later = s.getPhase() != Supply.Phase.CANCELLED && s.getPhase() != Supply.Phase.MERGED
                && changed.stream().allMatch(f -> f == Field.TITLE || !s.isFreightClosed() && (f == Field.FREIGHT || f == Field.FREIGHT_DUE));
        if (!later) {
            throw new DomainException.Conflict(SupplyError.FIELD_LOCKED);
        }
    }

    private Place place(Supply s, SupplyDetails d, EditCommand c) {
        SupplyEdit e = c.field();
        return switch (e.target()) {
            case SUPPLY -> e == SupplyEdit.RATE ? rate(d, c.targetId())
                    : new Place(Facts.SUPPLY, e == SupplyEdit.FREIGHT ? Facts.SUPPLY : null, SupplyFields.supply(e, s, d), null);
            case UPLOAD -> {
                long doc = document(s, c.targetId()).getId();
                yield new Place(Facts.upload(doc), null, SupplyFields.upload(d, doc), null);
            }
            case DOCUMENT -> {
                OrderEvidence v = order(s, c.targetId());
                yield new Place(v.key(), e == SupplyEdit.TOTAL ? v.totalBasis() : null, fields.document(e, document(s, c.targetId())), null);
            }
            case CARD -> {
                CardGroup g = d.cards().group(c.targetId()).filter(x -> x.productId() == null)
                        .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
                yield new Place(Facts.card(g.key()), null, cards.value(e, g, d), null);
            }
            case LINE -> {
                SupplyLine l = lines.findById(number(c.targetId())).filter(x -> x.getSupplyId() == s.getId())
                        .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
                if (LineParts.part(l.getSourceKey()) && WHOLE_LINE.contains(e)) {
                    throw new DomainException.Conflict(SupplyError.LINE_SPLIT);
                }
                LineBasis b = json.read(l.getFacts(), LineBasis.class);
                yield new Place(l.getSourceKey(), b.basis().get(e.field()), SupplyFields.line(e, l, d, b), l);
            }
        };
    }

    /** A line is put only to another line of a new card. */
    private static void joins(SupplyEdit field, String value, Place p, SupplyDetails d) {
        boolean other = field == SupplyEdit.CARD && value != null && !Facts.OWN.equals(value);
        if (other && (value.equals(p.scope) || d.cards().groups().stream().filter(g -> g.productId() == null).flatMap(g -> g.lines().stream())
                .noneMatch(m -> m.line().equals(value)))) {
            throw new DomainException.Conflict(SupplyError.VALIDATION);
        }
    }

    private static Place rate(SupplyDetails d, String currency) {
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return new Place(Facts.rate(currency), null, SupplyFields.rate(d, currency), null);
    }

    private SupplyDocument document(Supply s, String id) {
        return documents.findById(number(id)).filter(x -> x.getSupplyId() == s.getId())
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    /** Pictures nothing was found on are not an order: there is nothing to say about one. */
    private OrderEvidence order(Supply s, String id) {
        OrderEvidence v = json.read(document(s, id).getEvidence(), OrderEvidence.class);
        if (v.key() == null) {
            throw new DomainException.NotFound(SupplyError.NOT_FOUND);
        }
        return v;
    }

    private static long number(String id) {
        if (id == null || !id.matches("\\d{1,18}")) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return Long.parseLong(id);
    }

    /** null — empty; a value that is not one is refused. */
    private String clean(SupplyEdit field, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = field.clean(value);
        if (v == null) {
            throw new DomainException.BadRequest(field == SupplyEdit.QTY ? SupplyError.BAD_QUANTITY : SupplyError.VALIDATION);
        }
        if (field == SupplyEdit.PRODUCT) {
            inCatalog(v);
        }
        if (field == SupplyEdit.CARD_CATEGORY && !cards.leaf(v) || field == SupplyEdit.CARD_SPECS && cards.specs(v) == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        if (field == SupplyEdit.SUPPLIER && !suppliers.existsById(Long.valueOf(v))) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return v;
    }

    /** A product sold in variants is chosen together with the variant: otherwise the units would have nowhere to go. */
    private void inCatalog(String value) {
        Choice c = Choice.parse(value);
        if (c.fresh() && c.productId() != null) {
            catalog.requireNewVariant(c.productId());
        } else if (!c.fresh() && !catalog.sold(c.productId(), c.variantId())) {
            throw new DomainException.Conflict(SupplyError.PRODUCT_GONE);
        }
    }

    private String answer(Question q, String given) {
        if (q.choices().stream().anyMatch(x -> x.value().equals(given))) {
            return given;
        }
        String v = switch (q.answer()) {
            case CHOICE -> null;
            case MONEY -> clean(SupplyEdit.UNIT, given);
            case COUNT -> clean(SupplyEdit.QTY, given);
            case TEXT -> clean(SupplyEdit.MARKING, given);
            case PRODUCT -> clean(SupplyEdit.PRODUCT, given);
        };
        if (v == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return v;
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
