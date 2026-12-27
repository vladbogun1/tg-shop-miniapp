package com.maxsolch.shop.procurement.domain.evidence;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A name taken apart. A feature the text says nothing about is absent, a feature with several values that cannot be one
 * is {@link #unclear()} — neither is ever filled with a guess.
 *
 * @param model    what must be the same on both sides: codes («a9», «zq4») and modifiers («plus», «ultimate+»)
 * @param words    other words of the name (a brand, a series, a print): missing ones forbid an automatic match
 * @param context  words that were there but decide nothing: codes of the title when the chosen option names its own
 */
public record ParsedVariant(Set<String> model, Set<String> words, Set<String> context, Map<Feature, String> features,
                            Set<Feature> unclear) {

    public ParsedVariant {
        model = Set.copyOf(model);
        words = Set.copyOf(words);
        context = Set.copyOf(context);
        features = Map.copyOf(features);
        unclear = Set.copyOf(unclear);
    }

    public String feature(Feature f) {
        return features.get(f);
    }

    boolean says(String word) {
        return model.contains(word) || words.contains(word) || context.contains(word);
    }

    boolean hasCode() {
        return model.stream().anyMatch(ParsedVariant::isCode);
    }

    /**
     * The chosen option over the title: what the option says wins, because a marketplace title lists everything that is
     * for sale («X1V2/X1 Air», «чёрный белый Soft Xsoft»).
     */
    ParsedVariant over(ParsedVariant title) {
        Map<Feature, String> f = new HashMap<>(title.features);
        f.keySet().removeAll(unclear);
        f.putAll(features);
        Set<Feature> open = union(title.unclear, unclear);
        open.removeAll(features.keySet());
        Set<String> seen = union(title.words, title.context);
        return hasCode()
                ? new ParsedVariant(model, words, union(seen, title.model), f, open)
                : new ParsedVariant(union(model, title.model), words, seen, f, open);
    }

    static boolean isCode(String word) {
        return word.chars().anyMatch(Character::isDigit);
    }

    static <T> Set<T> union(Set<T> a, Set<T> b) {
        Set<T> out = new HashSet<>(a);
        out.addAll(b);
        return out;
    }
}
