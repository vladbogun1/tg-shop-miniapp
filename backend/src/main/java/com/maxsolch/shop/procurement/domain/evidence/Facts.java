package com.maxsolch.shop.procurement.domain.evidence;

import java.util.HashMap;
import java.util.Map;

/**
 * What people said about a document: answers and edits, by the place ({@code line key}, {@code document key},
 * {@code supply}) and the field. A fact stands only while the grounds it was given for are the same.
 */
public record Facts(Map<String, Fact> all) {

    public static final String SUPPLY = "supply";
    /** «I cannot tell»: the position is put aside, nothing is guessed. */
    public static final String UNKNOWN = "UNKNOWN";
    /** a new card for this line alone */
    public static final String OWN = "OWN";
    private static final String CARD = "card:";
    public static final Facts NONE = new Facts(Map.of());

    /** @param basis the fingerprint of the question or of the readings; null — true whatever was read */
    public record Fact(String value, String basis) {
    }

    /** A question a person could not answer. */
    public record Aside(String scope, Field field) {
    }

    public Facts {
        all = Map.copyOf(all);
    }

    public static String key(String scope, Field field) {
        return scope + "|" + field;
    }

    public Facts with(String scope, Field field, String value, String basis) {
        Map<String, Fact> m = new HashMap<>(all);
        m.put(key(scope, field), new Fact(value, basis));
        return new Facts(m);
    }

    /** The scope of the rate of a currency: one for the whole supply. */
    public static String rate(String currency) {
        return "rate:" + currency;
    }

    /** The scope of the pictures uploaded together. */
    public static String upload(long documentId) {
        return "upload:" + documentId;
    }

    /** The scope of a card that is not in the shop yet, by {@link ReviewResult.CardGroup#key}. */
    public static String card(String key) {
        return CARD + key;
    }

    /** Keys of the new cards something was said about. */
    java.util.Set<String> cards() {
        return all.keySet().stream().filter(k -> k.startsWith(CARD)).map(k -> k.substring(CARD.length(), k.lastIndexOf('|')))
                .collect(java.util.stream.Collectors.toSet());
    }

    /** The questions put aside. An unknown delivery is not one of them: it is an answer, the bill comes later. */
    public java.util.List<Aside> aside() {
        return all.entrySet().stream().filter(e -> UNKNOWN.equals(e.getValue().value())).map(Map.Entry::getKey).sorted()
                .map(k -> new Aside(k.substring(0, k.lastIndexOf('|')), Field.valueOf(k.substring(k.lastIndexOf('|') + 1))))
                .filter(a -> a.field() != Field.FREIGHT).toList();
    }

    /** What was said, whatever was read meanwhile; null — nothing. */
    public Fact said(String scope, Field field) {
        return all.get(key(scope, field));
    }

    /** null — nothing was said, or it was said about other readings. */
    String get(String scope, Field field, String basis) {
        Fact f = all.get(key(scope, field));
        return f == null || (f.basis() != null && !f.basis().equals(basis)) ? null : f.value();
    }
}
