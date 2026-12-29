package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Candidate;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Match;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Outcome;
import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Remembered;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the line is and which card of the shop it means. A verified memory or the single execution that fits decides;
 * a person may choose any card, but one that contradicts the words of the order needs a reason.
 *
 * @param differs what the chosen card says against the order; empty — nothing
 */
record LineIdentity(ParsedVariant facts, Match match, Choice product, Proof name, Field asks, Proof productProof, Set<String> differs) {

    /** @param unitMinor the price of the line the card was chosen for */
    record Answered(Choice card, long unitMinor) {

        /** Cut names of different goods are often equal; their prices are not. */
        boolean suits(Row r) {
            Long unit = r.unit().only(Printed::money);
            return unit != null && Math.max(unit, unitMinor) * 10 <= Math.min(unit, unitMinor) * 11;
        }
    }

    /** The tools that do not change from line to line. */
    record Tools(VariantParser parser, CatalogMatcher matcher, List<ShopItem> offers, Map<String, Remembered> memory, Map<String, Answered> answered,
                 Long supplier) {

        Tools of(Long supplierId) {
            return new Tools(parser, matcher, offers, memory, answered, supplierId);
        }

        /** @param cards {@link LineIdentity#answered} */
        Tools with(Map<String, Answered> cards) {
            return new Tools(parser, matcher, offers, memory, cards, supplier);
        }

        Remembered known(String title, String variant) {
            String key = MemoryRule.hex(supplier, title, variant);
            return supplier == null || key == null ? null : memory.get(key);
        }
    }

    static LineIdentity of(Row r, Facts said, Tools t) {
        String basis = basis(r);
        String title = or(said.get(r.key(), Field.MODEL, basis), r.title().shown());
        String option = extra(or(said.get(r.key(), Field.MARKING, basis), clearest(r, t.parser())), said.get(r.key(), Field.COLOR, basis), r);
        ParsedVariant facts = t.parser().line(title, option);
        Remembered known = t.known(r.title().shown(), r.variant().shown());
        Field asks = asks(r, said, basis, t.parser());
        Proof name = name(r, said, basis, asks, known);
        Match match = t.matcher().match(facts, t.offers());
        String chosen = said.get(r.key(), Field.PRODUCT, basis);
        if (chosen != null && !Facts.UNKNOWN.equals(chosen)) {
            return chosen(facts, match, Choice.parse(chosen), name, asks, said.get(r.key(), Field.PRODUCT_REASON, basis), t);
        }
        if (Facts.UNKNOWN.equals(chosen)) {
            return new LineIdentity(facts, match, null, name, asks, Proof.of(Field.PRODUCT, Status.BLOCKED, null, "put-aside"), Set.of());
        }
        Answered like = t.answered().get(words(r));
        Choice same = like != null && like.suits(r) ? like.card() : null;
        if (same != null && name.status() != Status.QUESTION && differs(facts, same.productId(), same.variantId(), t).isEmpty()) {
            return new LineIdentity(facts, match, same, name, asks, Proof.of(Field.PRODUCT, Status.MANUAL, id(same), "same-words"), Set.of());
        }
        if (known != null && known.verified() && differs(facts, known.productId(), known.variantId(), t).isEmpty()) {
            Choice c = new Choice(known.productId(), known.variantId(), false);
            return new LineIdentity(facts, match, c, name, asks, Proof.of(Field.PRODUCT, Status.PROVEN, id(c), "verified-memory"), Set.of());
        }
        if (match.outcome() == Outcome.EXACT && name.status() != Status.QUESTION) {
            Choice c = new Choice(match.exact().productId(), match.exact().variantId(), false);
            return new LineIdentity(facts, match, c, name, asks, Proof.of(Field.PRODUCT, Status.PROVEN, id(c), "single-execution"), Set.of());
        }
        return new LineIdentity(facts, match, null, name, asks, Proof.of(Field.PRODUCT, Status.QUESTION, null, "choose"), Set.of());
    }

    /** What people chose in this very supply, by the words of the line: the same goods in the next order are not asked about again. */
    static Map<String, Answered> answered(List<Row> rows, Facts said) {
        Map<String, Answered> out = new java.util.HashMap<>();
        Set<String> several = new java.util.HashSet<>();
        for (Row r : rows) {
            String chosen = said.get(r.key(), Field.PRODUCT, basis(r));
            Choice c = chosen == null || Facts.UNKNOWN.equals(chosen) ? null : Choice.parse(chosen);
            Long unit = r.unit().only(Printed::money);
            if (c != null && !c.fresh() && unit != null) {
                Answered other = out.put(words(r), new Answered(c, unit));
                if (other != null && !other.card().equals(c)) {
                    several.add(words(r));
                }
            }
        }
        out.keySet().removeAll(several);
        return out;
    }

    private static String words(Row r) {
        return ReviewInput.words(r.title().shown(), r.variant().shown());
    }

    static String basis(Row r) {
        return Fingerprint.of(Field.NAME, r.title(), r.variant());
    }

    static String id(Choice c) {
        return c.fresh() ? c.productId() == null ? Choice.NEW : c.productId() + "/" + Choice.NEW : ReviewInput.Known.key(c.productId(), c.variantId());
    }

    private static LineIdentity chosen(ParsedVariant facts, Match match, Choice c, Proof name, Field asks, String reason, Tools t) {
        Set<String> differs = c.fresh() && c.productId() != null ? variantDiffers(facts, match, c.productId(), t) : c.fresh() ? match.has(null) ? Set.of("такая карточка в магазине уже есть") : Set.of()
                : differs(facts, c.productId(), c.variantId(), t);
        Status s = differs.isEmpty() || reason != null ? Status.MANUAL : Status.BLOCKED;
        return new LineIdentity(facts, match, c, name, asks, new Proof(Field.PRODUCT, s, id(c), reason == null ? "chosen" : "chosen-with-reason", List.copyOf(differs)), differs);
    }

    /** A variant to be added: there is none like it yet, and the card itself is the same thing. */
    private static Set<String> variantDiffers(ParsedVariant facts, Match match, java.util.UUID product, Tools t) {
        if (match.has(product)) {
            return Set.of("такой вариант уже есть");
        }
        return t.offers().stream().filter(o -> o.productId().equals(product)).map(o -> t.matcher().familyDifferences(facts, o.facts()))
                .min(java.util.Comparator.comparingInt(Set::size)).orElse(Set.of("карточки нет в каталоге"));
    }

    /** The card is gone from the catalogue — that is a contradiction too. */
    private static Set<String> differs(ParsedVariant facts, java.util.UUID product, java.util.UUID variant, Tools t) {
        return t.offers().stream().filter(o -> o.productId().equals(product) && java.util.Objects.equals(o.variantId(), variant)).findFirst()
                .map(o -> t.matcher().differences(facts, o.facts())).orElse(Set.of("карточки нет в каталоге"));
    }

    private static Proof name(Row r, Facts said, String basis, Field asks, Remembered known) {
        String shown = r.title().shown();
        if (Facts.UNKNOWN.equals(said.get(r.key(), Field.NAME, basis))) {
            return Proof.of(Field.NAME, Status.BLOCKED, shown, "put-aside");
        }
        if (said.get(r.key(), Field.NAME, basis) != null || (asks == null && saidPart(r, said, basis))) {
            return Proof.of(Field.NAME, Status.MANUAL, shown, "looked");
        }
        if (asks != null) {
            Seen s = asks == Field.MODEL ? r.title() : r.variant();
            return new Proof(Field.NAME, Status.QUESTION, shown, "readings-differ", s.values(x -> x).stream().toList());
        }
        boolean own = r.title().independent() && (r.variant().empty() || r.variant().independent());
        if (own || (known != null && known.verified())) {
            return Proof.of(Field.NAME, Status.PROVEN, shown, own ? "own-recognizer" : "verified-memory");
        }
        return Proof.of(Field.NAME, Status.UNCONFIRMED, shown, "readings-agree");
    }

    private static boolean saidPart(Row r, Facts said, String basis) {
        return said.get(r.key(), Field.MODEL, basis) != null || said.get(r.key(), Field.COLOR, basis) != null || said.get(r.key(), Field.MARKING, basis) != null;
    }

    /** What the readings tell differently: the model, the colour or another word of the chosen option. */
    private static Field asks(Row r, Facts said, String basis, VariantParser parser) {
        if (r.title().empty() || r.title().conflict(Printed::codes)) {
            return said.get(r.key(), Field.MODEL, basis) == null ? Field.MODEL : null;
        }
        if (!r.variant().conflict(Printed::option)) {
            return null;
        }
        Set<ParsedVariant> ways = r.variant().values(v -> parser.line("", v));
        if (ways.size() == 1) {
            return null;                    // the words differ, their meaning does not: «黑» and «黑色»
        }
        Set<Object> rest = new java.util.HashSet<>();
        ways.forEach(w -> rest.add(java.util.Arrays.asList(w.model(), w.words(), w.unclear(), without(w))));
        Field f = rest.size() == 1 ? Field.COLOR : Field.MARKING;
        return said.get(r.key(), f, basis) == null ? f : null;
    }

    /** Of two spellings of one option — the one that tells the shop all the shown one does, and something more. */
    private static String clearest(Row r, VariantParser parser) {
        String shown = r.variant().shown();
        if (r.variant().empty() || r.variant().conflict(Printed::option)) {
            return shown;
        }
        ParsedVariant said = parser.line("", shown);
        return r.variant().values(v -> v).stream().filter(v -> {
            ParsedVariant p = parser.line("", v);
            return java.util.Objects.equals(p.model(), said.model()) && p.features().size() > said.features().size()
                    && p.features().entrySet().containsAll(said.features().entrySet());
        }).findFirst().orElse(shown);
    }

    private static Map<Feature, String> without(ParsedVariant w) {
        Map<Feature, String> m = new java.util.HashMap<>(w.features());
        m.remove(Feature.COLOR);
        return m;
    }

    /** The typed colour stands instead of the options that were read differently. */
    private static String extra(String option, String color, Row r) {
        if (color == null) {
            return option;
        }
        return r.variant().conflict(Printed::option) ? color : or(option, "") + " " + color;
    }

    private static String or(String a, String b) {
        return a == null || Facts.UNKNOWN.equals(a) ? b : a;
    }

    /** The question to ask while no card is chosen: the closest reason the match gives. */
    QuestionCode code() {
        return match.question() == null || match.question() == QuestionCode.Q4 ? QuestionCode.Q7 : match.question();
    }

    String why() {
        if (match.outcome() == Outcome.NONE) {
            return cut() ? "Название на скрине обрезано, модель не видна. Выберите карточку сами." : match.near().isEmpty() ? "Такого товара в магазине нет." : "Точно такой карточки нет, есть похожие.";
        }
        if (match.outcome() == Outcome.EXACT) {
            return "Название прочитано по-разному.";
        }
        Candidate first = match.candidates().getFirst();
        if (!first.close()) {
            return "Точно такой карточки нет, есть похожие.";
        }
        if (match.candidates().size() > 1) {
            return "Подходит несколько карточек: " + match.candidates().size() + ".";
        }
        String order = labels(first, f -> facts.feature(f) == null);
        String card = labels(first, first::silent);
        return first.missing().isEmpty() ? "В названиях есть отличия." : !order.isEmpty() ? "В заказе не указано: " + order + "."
                : !card.isEmpty() ? "В карточке не указано: " + card + "." : "Проверьте: " + labels(first, f -> true) + ".";
    }

    /** The shop itself shortened the name before its model: nothing can be said about the catalogue. */
    private boolean cut() {
        String title = name.value() == null ? "" : name.value().strip();
        return (title.endsWith("…") || title.endsWith("...")) && Printed.codes(title).isEmpty();
    }

    private static String labels(Candidate c, java.util.function.Predicate<Feature> which) {
        return c.missing().stream().filter(which).map(LineIdentity::label).sorted().collect(java.util.stream.Collectors.joining(", "));
    }

    static String label(Feature f) {
        return switch (f) {
            case GENERATION -> "версия";
            case COLOR -> "цвет";
            case SURFACE -> "поверхность";
            case BASE -> "основа";
            case PACKAGING -> "упаковка";
            case SIZE -> "размер";
            case CUT -> "раскрой";
            case SET_SIZE -> "количество в комплекте";
            case CONNECTOR -> "разъём";
            case MICROPHONE -> "микрофон";
        };
    }
}
