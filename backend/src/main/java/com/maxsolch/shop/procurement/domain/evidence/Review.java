package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CloserLook;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * From the readings of the pictures and what people said to the lines, the money and the cards of the shop. Pure: no
 * clock, no database, no network; run again after every new reading and every answer, it always starts from the originals.
 */
public final class Review {

    private final VariantParser parser;
    private final CatalogMatcher matcher;
    private final Dictionary dictionary;

    public Review(Dictionary dictionary) {
        this.dictionary = dictionary;
        this.parser = new VariantParser(dictionary);
        this.matcher = new CatalogMatcher(dictionary);
    }

    public ReviewResult evaluate(ReviewInput in) {
        List<ReconciledPage> pages = laid(in.pages(), in.closer(), in.can());
        LineIdentity.Tools tools = new LineIdentity.Tools(parser, matcher, in.offers(), in.memory(), Map.of(), null);
        ReviewInput printed = in.unanswered();
        List<Stitch.Document> docs = withManual(Stitch.documents(ShopPage.asked(pages).stream().map(ReconciledPage::withoutNames).toList(), in.overlaps(), in.facts(),
                d -> new DocumentReview(d, printed, tools).whole() || new DocumentReview(d, in, tools).whole()), in);
        docs = docs.stream().map(LostGoods::named).toList();
        docs = withNamed(docs, pages, in.facts());
        LineIdentity.Tools knowing = tools.with(LineIdentity.answered(docs.stream().flatMap(d -> d.items().stream()).map(Stitch.Item::row).toList(), in.facts()));
        List<Document> out = new ArrayList<>();
        List<Question> questions = new ArrayList<>();
        for (Stitch.Document d : docs) {
            if (Question.SAME.equals(in.facts().get(d.key(), Field.SAME_ORDER, null))) {
                continue;                   // bought once, uploaded twice
            }
            DocumentReview r = new DocumentReview(d, in, knowing);
            out.add(r.run());
            questions.addAll(r.questions());
        }
        String freight = in.facts().get(Facts.SUPPLY, Field.FREIGHT, Facts.SUPPLY);
        if (freight == null && !out.isEmpty()) {
            questions.add(Questions.freight());
        }
        java.util.Set<String> known = new java.util.HashSet<>(in.cards());
        known.addAll(in.facts().cards());
        return new ReviewResult(List.copyOf(out), ordered(questions), closer(pages, in.closer()), blockers(out, questions),
                NewCards.of(out.stream().flatMap(d -> d.lines().stream()).toList(), in.facts(), known, dictionary));
    }

    /** First what the document is made of, then the goods, then the money, then the delivery. */
    private static List<Question> ordered(List<Question> questions) {
        List<Question> q = new ArrayList<>(questions);
        q.sort(Comparator.comparingInt(x -> switch (x.code()) {
            case Q1, Q2, Q3 -> 0;
            case Q11 -> 3;
            default -> x.field() == Field.TOTAL || x.field() == Field.BELONGS ? 2 : 1;
        }));
        return List.copyOf(q);
    }

    /** The rows two readings disagree about, before anything is known of the goods and the shop. */
    public static List<CloserLook> doubts(List<ReviewInput.PageReadings> pages, OcrPage.Abilities can) {
        return closer(laid(pages, Map.of(), can), Map.of());
    }

    private static List<ReconciledPage> laid(List<ReviewInput.PageReadings> pages, Map<String, Reading.Block> looks, OcrPage.Abilities can) {
        return pages.stream().map(p -> Reconcile.page(p.pageId(), p.a(), p.b(), looks, p.ocr(), can)).toList();
    }

    /** One closer look at a doubtful row; what is still doubtful after it goes to a person. */
    private static List<CloserLook> closer(List<ReconciledPage> pages, Map<String, Reading.Block> looks) {
        List<CloserLook> out = new ArrayList<>();
        for (ReconciledPage p : pages) {
            p.rows().stream().filter(r -> !r.looked() && r.unsure() && (r.item() || r.kind().takesOff() || r.kind().charges() || r.kind() == Kind.TOTAL))
                    .filter(r -> r.box() != null && !looks.containsKey(r.key()))
                    .forEach(r -> out.add(new CloserLook(p.pageId(), r.key(), r.item(), r.box())));
        }
        return out;
    }

    private static List<Stitch.Document> withManual(List<Stitch.Document> docs, ReviewInput in) {
        if (in.manual().isEmpty()) {
            return docs;
        }
        List<Stitch.Document> out = new ArrayList<>();
        for (Stitch.Document d : docs) {
            List<Stitch.Item> items = new ArrayList<>(d.items());
            in.manual().stream().filter(m -> d.key().equals(m.documentKey())).forEach(m -> items.add(typed(m)));
            out.add(new Stitch.Document(d.key(), d.heads(), items, d.seams(), d.holes()));
        }
        List<Stitch.Item> alone = in.manual().stream()
                .filter(m -> docs.stream().noneMatch(d -> d.key().equals(m.documentKey()))).map(Review::typed).toList();
        if (!alone.isEmpty()) {
            out.add(new Stitch.Document("manual", List.of(), alone, List.of(), List.of()));
        }
        return out;
    }

    /** «Ещё товар» about an unread place is a line of that order: its number, price and card are asked about like of any other. */
    private static List<Stitch.Document> withNamed(List<Stitch.Document> docs, List<ReconciledPage> pages, Facts facts) {
        Map<String, Row> names = new java.util.HashMap<>();
        pages.stream().flatMap(p -> p.rows().stream()).filter(r -> r.nameOnly() || r.noNumbers()).forEach(r -> names.put(r.place().key(), r));
        List<Stitch.Document> out = new ArrayList<>();
        for (Stitch.Document d : docs) {
            Map<String, Row> more = new java.util.LinkedHashMap<>();
            d.holes().stream().filter(h -> "ITEM".equals(facts.get(h.key(), Field.HOLE, h.key())))
                    .forEach(h -> more.put(h.key(), names.getOrDefault(h.key(), h.line())));
            List<Stitch.Item> items = new ArrayList<>(d.items());
            more.values().forEach(r -> items.add(new Stitch.Item(r.key(), List.of(r))));
            out.add(new Stitch.Document(d.key(), d.heads(), items, d.seams(), d.holes()));
        }
        return out;
    }

    private static Stitch.Item typed(TypedLine m) {
        Seen none = Seen.NOTHING;
        Row r = new Row(m.key(), null, Kind.ITEM, null, null, Seen.of(m.title(), null, null), null, Seen.of(m.variant(), null, null), null,
                none, none, none, none, none, none, none, null, null, false, false, false, false, true);
        return new Stitch.Item(m.key(), List.of(r));
    }

    private static Set<Blocker> blockers(List<Document> docs, List<Question> questions) {
        Set<Blocker> out = EnumSet.noneOf(Blocker.class);
        List<Line> lines = docs.stream().flatMap(d -> d.lines().stream()).filter(l -> !l.skipped()).toList();
        if (lines.isEmpty()) {
            out.add(Blocker.NO_LINES);
        }
        if (!questions.isEmpty()) {
            out.add(Blocker.QUESTIONS);
        }
        for (Line l : lines) {
            if (l.product() == null) {
                out.add(Blocker.NO_PRODUCT);
            }
            l.proofs().values().forEach(p -> {
                if (p.status() == Status.UNCONFIRMED) {
                    out.add(Blocker.UNCONFIRMED);
                } else if (p.status() == Status.BLOCKED) {
                    out.add(Blocker.DEFERRED);
                }
            });
        }
        for (Document d : docs) {
            Set<InvoiceMoney.Problem> p = d.money().problems();
            if (p.contains(InvoiceMoney.Problem.NO_RATE)) {
                out.add(Blocker.NO_RATE);
            }
            if (p.stream().anyMatch(x -> x != InvoiceMoney.Problem.NO_RATE) || !d.proofs().get(Field.TOTAL).status().settled()) {
                out.add(Blocker.MONEY);
            }
        }
        return out;
    }
}
