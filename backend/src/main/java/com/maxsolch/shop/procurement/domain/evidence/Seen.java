package com.maxsolch.shop.procurement.domain.evidence;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * One printed value as every reader saw it. The AI readings A, B and T are one family of witnesses: they may agree on
 * the same mistake, so their agreement is not yet a proof. C is the recognizer of our own server.
 */
public record Seen(Map<Source, String> by) {

    public enum Source { A, B, T, C }

    static final Seen NOTHING = new Seen(Map.of());

    public Seen {
        by = Map.copyOf(by);
    }

    static Seen of(String a, String b, String t) {
        Map<Source, String> by = new EnumMap<>(Source.class);
        put(by, Source.A, a);
        put(by, Source.B, b);
        put(by, Source.T, t);
        return by.isEmpty() ? NOTHING : new Seen(by);
    }

    Seen with(Source s, String value) {
        Map<Source, String> m = by.isEmpty() ? new EnumMap<>(Source.class) : new EnumMap<>(by);
        put(m, s, value);
        return new Seen(m);
    }

    /** Different values in the order of the readers; a value the parser cannot understand takes no part. */
    <V> Set<V> values(Function<String, V> parse) {
        Set<V> out = new LinkedHashSet<>();
        for (Source s : Source.values()) {
            V v = by.containsKey(s) ? parse.apply(by.get(s)) : null;
            if (v != null) {
                out.add(v);
            }
        }
        return out;
    }

    <V> V only(Function<String, V> parse) {
        Set<V> all = values(parse);
        return all.size() == 1 ? all.iterator().next() : null;
    }

    boolean conflict(Function<String, ?> parse) {
        return values(parse).size() > 1;
    }

    /** At least two of the AI's looks saw it. */
    boolean twice() {
        return by.keySet().stream().filter(s -> s != Source.C).count() > 1;
    }

    boolean independent() {
        return by.containsKey(Source.C);
    }

    boolean empty() {
        return by.isEmpty();
    }

    /** The text to show: the closer look first. */
    String shown() {
        for (Source s : new Source[]{Source.T, Source.A, Source.B, Source.C}) {
            if (by.containsKey(s)) {
                return by.get(s);
            }
        }
        return null;
    }

    private static void put(Map<Source, String> by, Source s, String v) {
        if (v != null && !v.isBlank()) {
            by.put(s, v.trim());
        }
    }
}
