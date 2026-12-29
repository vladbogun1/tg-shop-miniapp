package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Member;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The cards the new goods of a supply become. One model of one colour is one card, whatever else differs is its variants —
 * the shop is laid out this way. Only lines that say the same words are put together; anything unclear stays a card of its own,
 * and a person may join and part them.
 */
final class NewCards {

    /** Another value of these is another card, never a variant. */
    static final Set<Feature> OWN_CARD = Set.of(Feature.COLOR, Feature.GENERATION);

    private NewCards() {
    }

    /** @param known keys of the cards somebody has already worked on: a card keeps its key while one of its lines has it */
    static List<CardGroup> of(List<Line> all, Facts said, Set<String> known, Dictionary words) {
        Map<String, Line> fresh = new LinkedHashMap<>();
        all.stream().filter(l -> !l.skipped() && l.product() != null && l.product().fresh()).forEach(l -> fresh.put(l.key(), l));
        Map<String, List<Line>> together = new LinkedHashMap<>();
        fresh.values().forEach(l -> together.computeIfAbsent(identity(l, fresh, said, new HashSet<>()), k -> new ArrayList<>()).add(l));
        List<CardGroup> out = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        Set<String> taken = new HashSet<>();
        for (List<Line> lines : together.values()) {
            Line first = lines.getFirst();
            String key = keys(lines).filter(k -> known.contains(k) && !taken.contains(k)).findFirst().orElse(first.key());
            taken.add(key);
            String name = Objects.requireNonNullElse(first.titleRu() == null ? first.title() : first.titleRu(), "").strip();
            // Another colour is another card here, so the colour is a part of its name.
            String color = words.color(name) == null ? words.color(option(first)) : null;
            String title = color == null ? name : (name + " " + color).strip();
            title = free(title, (name + " " + option(first)).strip(), titles);
            out.add(new CardGroup(key, first.product().productId(), title, members(lines, said, first.product().productId() != null)));
        }
        return List.copyOf(out);
    }

    /** Two cards a person has parted must be told from each other: by the option in full, and when that is the same too — by a number. */
    private static String free(String title, String full, Set<String> taken) {
        String out = title;
        for (int n = 1; !taken.add(out.toLowerCase(java.util.Locale.ROOT)); n++) {
            out = n == 1 ? full : title + " (" + n + ")";
        }
        return out;
    }

    /** The work done on the card of a line stays with its first part when the line is divided. */
    private static java.util.stream.Stream<String> keys(List<Line> lines) {
        return java.util.stream.Stream.concat(lines.stream().map(Line::key), lines.stream().map(l -> LineParts.whole(l.key())));
    }

    /** Equal for the lines of one card. */
    private static String identity(Line l, Map<String, Line> fresh, Facts said, Set<String> seen) {
        if (l.product().productId() != null) {
            return "product:" + l.product().productId();
        }
        String to = said.get(l.key(), Field.CARD, null);
        String with = to == null || fresh.containsKey(to) || Facts.OWN.equals(to) ? to : LineParts.key(to, 1);
        if (with != null && !Facts.OWN.equals(with) && fresh.containsKey(with) && seen.add(l.key()) && fresh.get(with).product().productId() == null) {
            return identity(fresh.get(with), fresh, said, seen);
        }
        ParsedVariant f = l.facts();
        if (Facts.OWN.equals(with) || f.model().isEmpty() || !f.unclear().isEmpty()) {
            return "own:" + l.key();
        }
        return "words:" + new TreeSet<>(f.model()) + new TreeSet<>(f.words()) + f.feature(Feature.COLOR) + "|" + f.feature(Feature.GENERATION);
    }

    /** @param needed the card exists already: what is added to it must have a name */
    private static List<Member> members(List<Line> lines, Facts said, boolean needed) {
        Set<Feature> vary = java.util.Arrays.stream(Feature.values()).filter(f -> !OWN_CARD.contains(f))
                .filter(f -> needed || lines.stream().map(l -> l.facts().feature(f)).distinct().count() > 1).collect(Collectors.toSet());
        Map<Map<Feature, String>, String> names = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        List<Member> out = new ArrayList<>();
        for (Line l : lines) {
            Map<Feature, String> kind = new EnumMap<>(Feature.class);
            vary.stream().filter(f -> l.facts().feature(f) != null).forEach(f -> kind.put(f, l.facts().feature(f)));
            String auto = !needed && vary.isEmpty() ? null : names.computeIfAbsent(kind, k -> {
                String name = k.entrySet().stream().map(e -> word(e.getKey(), e.getValue())).collect(Collectors.joining(" / "));
                return !name.isEmpty() && taken.add(name) ? name : option(l);
            });
            String typed = said.get(l.key(), Field.VARIANT, null);
            out.add(new Member(l.key(), typed != null ? typed : auto == null || auto.isEmpty() ? null : auto));
        }
        return List.copyOf(out);
    }

    private static String option(Line l) {
        return Objects.requireNonNullElse(l.variantRu() == null ? l.variant() : l.variantRu(), "").strip();
    }

    /** As the variants of the shop are called. */
    static String word(Feature f, String value) {
        return switch (f) {
            case BASE -> value.equals("XSOFT") ? "XSoft" : value.charAt(0) + value.substring(1).toLowerCase(java.util.Locale.ROOT);
            case PACKAGING -> Map.of("TUBE", "Тубус", "ENVELOPE", "Конверт", "STANDARD", "Обычная упаковка").getOrDefault(value, value);
            case SURFACE -> Map.of("FINE", "Гладкая", "COARSE", "Грубая").getOrDefault(value, value);
            case CUT -> Map.of("THUMB", "С петлёй под палец", "STRAIGHT", "Прямой").getOrDefault(value, value);
            case CONNECTOR -> Map.of("JACK", "3.5 мм", "USB_C", "Type-C").getOrDefault(value, value);
            case MICROPHONE -> value.equals("YES") ? "С микрофоном" : "Без микрофона";
            case SET_SIZE -> value + " шт";
            default -> value;
        };
    }

    /**
     * How to add what the shop has not: a variant of the one card whose model and colour are the same and which is sold in variants,
     * or a card of its own. Null — several cards would do, a person decides.
     */
    static String suggestion(ParsedVariant line, Collection<CatalogMatcher.Candidate> near, CatalogMatcher matcher) {
        Map<java.util.UUID, Boolean> family = new HashMap<>();
        near.stream().filter(c -> c.doubts().isEmpty() && !c.offer().archived() && matcher.familyDifferences(line, c.offer().facts()).isEmpty())
                .forEach(c -> family.merge(c.offer().productId(), c.offer().variantId() != null, Boolean::logicalOr));
        if (family.isEmpty()) {
            return ReviewResult.Choice.NEW;
        }
        return family.size() == 1 && family.values().iterator().next() ? family.keySet().iterator().next() + "/" + ReviewResult.Choice.NEW : null;
    }
}
