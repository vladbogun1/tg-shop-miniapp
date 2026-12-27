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
    public static final Facts NONE = new Facts(Map.of());

    /** @param basis the fingerprint of the question or of the readings; null — true whatever was read */
    public record Fact(String value, String basis) {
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

    /** null — nothing was said, or it was said about other readings. */
    String get(String scope, Field field, String basis) {
        Fact f = all.get(key(scope, field));
        return f == null || (f.basis() != null && !f.basis().equals(basis)) ? null : f.value();
    }
}
