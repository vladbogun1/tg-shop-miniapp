package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.SupplyCards.Made;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.LineParts;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything that is known about some orders of a draft besides their readings: what people said, the lines typed by hand, what the AI
 * has prepared for their new cards. It follows the orders when they go to another supply. Whose a word is, its place tells: the places
 * begin with the number of the picture.
 *
 * @param crossed a line that goes is put into one card with a line that stays, or the other way round
 */
public record DraftGoods(Map<String, Fact> facts, List<TypedLine> typed, Map<String, Work> works, Map<String, Made> made, boolean crossed) {

    /** The order made only of lines typed by hand. */
    public static final String TYPED = "manual";
    private static final Pattern PICTURE = Pattern.compile("^p(\\d+)");
    private static final String UPLOAD = Facts.upload(0).replace("0", "");
    private static final String CARD = Facts.card("");

    /**
     * @param uploads the numbers of the documents that go
     * @param files   their pictures
     * @param manual  the order of the lines typed by hand goes too
     */
    public static DraftGoods of(SupplyDetails d, Set<Long> uploads, Set<Long> files, boolean manual) {
        Predicate<String> read = k -> {
            Matcher m = PICTURE.matcher(k);
            return m.find() && files.contains(Long.valueOf(m.group(1)));
        };
        Set<String> typed = new HashSet<>();
        d.typed().stream().filter(t -> t.documentKey() == null || TYPED.equals(t.documentKey()) ? manual : read.test(t.documentKey()))
                .forEach(t -> typed.add(t.key()));
        Predicate<String> line = k -> typed.contains(LineParts.whole(k)) || read.test(k);
        Predicate<String> goes = scope -> scope.startsWith(UPLOAD) ? uploads.contains(Long.valueOf(scope.substring(UPLOAD.length())))
                : TYPED.equals(scope) ? manual : line.test(scope.startsWith(CARD) ? scope.substring(CARD.length()) : scope);
        Map<String, Fact> facts = new HashMap<>();
        boolean crossed = false;
        for (Map.Entry<String, Fact> e : d.facts().entrySet()) {
            int bar = e.getKey().lastIndexOf('|');
            String scope = e.getKey().substring(0, bar);
            if (goes.test(scope)) {
                facts.put(e.getKey(), e.getValue());
            }
            boolean joins = Field.CARD.name().equals(e.getKey().substring(bar + 1)) && !Facts.OWN.equals(e.getValue().value());
            crossed |= joins && line.test(e.getValue().value()) != goes.test(scope);
        }
        return new DraftGoods(facts, d.typed().stream().filter(t -> typed.contains(t.key())).toList(), of(d.cards().works(), line), of(d.cards().made(), line),
                crossed);
    }

    private static <T> Map<String, T> of(Map<String, T> all, Predicate<String> line) {
        Map<String, T> out = new HashMap<>(all);
        out.keySet().removeIf(line.negate());
        return out;
    }
}
