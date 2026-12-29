package com.maxsolch.shop.procurement.domain.evidence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Finds the sellable execution (a product with its variant) a document line means. A candidate is thrown out only by a
 * contradiction; it is chosen by itself only when it is the single one left AND nothing about it is unsaid. Similarity
 * of names orders the list for a person and never decides.
 */
public final class CatalogMatcher {

    private static final int SHOWN = 8;

    /** @param facts {@link VariantParser#offer} of the title and the variant name */
    public record ShopItem(UUID productId, UUID variantId, ParsedVariant facts, boolean archived) {
    }

    /**
     * @param missing what the candidate says and the line does not: to be asked
     * @param doubts  words one side has and the other has not; they forbid an automatic choice, not the candidate
     * @param close   it has the code of the line, or the line says its whole name; without that only a common word, like the brand,
     *                brought it here, and it is not shown as «this is probably it»
     */
    public record Candidate(ShopItem offer, Set<Feature> missing, Set<String> doubts, int score, boolean close) {

        /** The card itself does not say it. */
        boolean silent(Feature f) {
            return offer.facts().feature(f) == null && !offer.facts().unclear().contains(f);
        }

        boolean exact() {
            return missing.isEmpty() && doubts.isEmpty();
        }
    }

    public enum Outcome {
        /** one execution, everything said: it may be taken without a question */
        EXACT,
        /** there are candidates, a person chooses or answers what is missing */
        ASK,
        /** nothing fits; {@link Match#near} shows the closest ones, so that a second card is not made by mistake */
        NONE
    }

    /** @param question what to ask, null for EXACT */
    public record Match(Outcome outcome, List<Candidate> candidates, List<Candidate> near, QuestionCode question) {

        public ShopItem exact() {
            return outcome == Outcome.EXACT ? candidates.getFirst().offer() : null;
        }

        /** The shop has this very execution, though a vaguer card may stand next to it. @param product null — of any card */
        boolean has(UUID product) {
            return candidates.stream().anyMatch(c -> c.exact() && !c.offer().archived() && (product == null || c.offer().productId().equals(product)));
        }
    }

    private final Dictionary dictionary;

    public CatalogMatcher(Dictionary dictionary) {
        this.dictionary = dictionary;
    }

    public Match match(ParsedVariant line, List<ShopItem> offers) {
        List<Candidate> fit = new ArrayList<>();
        List<Candidate> near = new ArrayList<>();
        for (ShopItem o : offers) {
            int score = score(line, o.facts());
            if (score > 0 && !line.anotherKind(o.facts())) {
                (contradicts(line, o.facts()) ? near : fit).add(compare(line, o));
            }
        }
        Comparator<Candidate> best = Comparator.comparing((Candidate c) -> !c.exact()).thenComparing(c -> !c.close()).thenComparing(c -> c.offer().archived())
                .thenComparing(c -> -c.score())
                .thenComparing(c -> c.offer().productId()).thenComparing(c -> c.offer().variantId(), Comparator.nullsFirst(Comparator.naturalOrder()));
        fit.sort(best);
        near.sort(best);
        List<Candidate> close = shown(near);
        if (fit.isEmpty()) {
            return new Match(Outcome.NONE, List.of(), close, close.isEmpty() ? null : QuestionCode.Q7);
        }
        if (fit.size() == 1 && fit.getFirst().exact() && !fit.getFirst().offer().archived()) {
            return new Match(Outcome.EXACT, fit, close, null);
        }
        List<Candidate> shown = shown(fit);
        return new Match(Outcome.ASK, shown, close, question(line, shown));
    }

    /** Next to a close one, those brought by a common word alone are only noise for the person who chooses. */
    private static List<Candidate> shown(List<Candidate> sorted) {
        boolean any = sorted.stream().anyMatch(Candidate::close);
        return sorted.stream().filter(c -> c.close() || !any).limit(SHOWN).toList();
    }

    private static boolean close(ParsedVariant line, ParsedVariant offer) {
        return offer.model().stream().anyMatch(w -> ParsedVariant.isCode(w) && line.says(w))
                || (line.model().stream().anyMatch(w -> glued(w, offer.model())))
                || (offer.model().stream().allMatch(line::says) && offer.words().stream().allMatch(line::says));
    }

    /** How close the two are, whether they contradict each other or not. */
    public Candidate compare(ParsedVariant line, ShopItem o) {
        return new Candidate(o, missing(line, o.facts()), doubts(line, o.facts()), score(line, o.facts()), close(line, o.facts()));
    }

    private boolean contradicts(ParsedVariant line, ParsedVariant offer) {
        return !differences(line, offer).isEmpty();
    }

    /** The line names a code or a modifier the card has not («plus»), or another value of a feature: not the same thing. */
    public Set<String> differences(ParsedVariant line, ParsedVariant offer) {
        return differences(line, offer, EnumSet.allOf(Feature.class));
    }

    /** Without what the variants of one card may differ in. */
    Set<String> familyDifferences(ParsedVariant line, ParsedVariant offer) {
        return differences(line, offer, NewCards.OWN_CARD);
    }

    private Set<String> differences(ParsedVariant line, ParsedVariant offer, Set<Feature> features) {
        Set<String> out = new TreeSet<>();
        if (line.anotherKind(offer)) {
            out.add("вид товара (" + String.join(", ", line.kinds()) + " / " + String.join(", ", offer.kinds()) + ")");
        }
        if (!offer.model().isEmpty()) {
            line.model().stream().filter(w -> !offer.says(w) && !glued(w, offer.model())).forEach(out::add);
        }
        for (Feature f : features) {
            String a = line.feature(f);
            String b = offer.feature(f);
            if (a != null && b != null && !a.equals(b) && !dictionary.alike(f, a, b)) {
                out.add(LineIdentity.label(f) + " (" + dictionary.word(f, a) + " / " + dictionary.word(f, b) + ")");
            }
        }
        return out;
    }

    /** A brand written together with the code: «wallhacksp005» and «sp005». Enough not to throw out, not to choose. */
    private static boolean glued(String word, Set<String> model) {
        return ParsedVariant.isCode(word) && model.stream().anyMatch(c -> c.length() > 2 && ParsedVariant.isCode(c) && word.endsWith(c));
    }

    /** Features one side leaves open: the line is silent or unclear, the card is silent or contradicts itself, or both are alike. */
    private static Set<Feature> missing(ParsedVariant line, ParsedVariant offer) {
        Set<Feature> out = EnumSet.noneOf(Feature.class);
        for (Feature f : Feature.values()) {
            String a = line.feature(f);
            String b = offer.feature(f);
            boolean silent = a == null ? b != null || line.unclear().contains(f) : !a.equals(b);
            if (silent || offer.unclear().contains(f)) {
                out.add(f);
            }
        }
        return out;
    }

    private static Set<String> doubts(ParsedVariant line, ParsedVariant offer) {
        Set<String> out = new HashSet<>();
        offer.model().stream().filter(w -> !line.model().contains(w)).forEach(out::add);
        offer.words().stream().filter(w -> !line.says(w)).forEach(out::add);
        line.model().stream().filter(w -> !offer.model().contains(w)).forEach(out::add);
        line.words().stream().filter(w -> !offer.says(w)).forEach(out::add);
        if (offer.model().isEmpty() && offer.words().isEmpty()) {
            out.add("?");                    // a card without a single word of its own («кабель розовый») is never chosen by itself
        }
        return out;
    }

    /** Common words, a code counts most; the colour and the size break ties. 0 = nothing in common. */
    private static int score(ParsedVariant line, ParsedVariant offer) {
        int s = 0;
        int unsaid = 0;
        for (String w : offer.model()) {
            s += line.model().contains(w) ? (ParsedVariant.isCode(w) ? 10 : 4) : line.says(w) ? 2 : 0;
            unsaid += line.says(w) ? 0 : 1;
        }
        s += line.model().stream().anyMatch(w -> !offer.says(w) && glued(w, offer.model())) ? 8 : 0;
        for (String w : offer.words()) {
            s += line.says(w) ? 3 : 0;
        }
        if (s == 0) {
            return 0;
        }
        for (Feature f : Feature.values()) {
            String a = line.feature(f);
            s += a != null && a.equals(offer.feature(f)) ? 3 : 0;
        }
        return Math.max(1, s - 5 * unsaid);
    }

    /** One feature apart — ask for it; otherwise the model itself is in question. */
    private static QuestionCode question(ParsedVariant line, List<Candidate> fit) {
        List<Candidate> sure = fit.stream()
                .filter(c -> !c.offer().facts().model().isEmpty() && line.model().containsAll(c.offer().facts().model())).toList();
        if (sure.isEmpty()) {
            return line.hasCode() ? QuestionCode.Q7 : QuestionCode.Q4;
        }
        return sure.stream().flatMap(c -> c.missing().stream().filter(f -> line.feature(f) == null || !c.silent(f))).min(Comparator.naturalOrder())
                .map(Feature::question).orElse(QuestionCode.Q7);       // what only the card is silent about is no question about the order
    }
}
