package com.maxsolch.shop.procurement.domain.evidence;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The words of supplier documents and of the catalogue, from a versioned text resource
 * ({@code procurement/evidence/dictionary-1.txt}). One line per fact, {@code #} starts a comment:
 * <pre>
 *   COLOR WHITE = белый | белая | white | 白色      a value of a feature and how it is written
 *   model = plus | pro | max                       a word that changes the model: it must match on both sides
 *   word ultimate = 大师版                          another way to write a word of the model
 *   noise = игровая мышь | wireless                says nothing about the execution
 *   kind коврик = коврик | mousepad | 鼠标垫         what sort of thing it is: two sorts are never one product
 *   alike COLOR GREEN LAKE_GREEN                   different words that may be the same thing: ask, do not exclude
 * </pre>
 */
public final class Dictionary {

    /** How something is written and what it means: a value of a feature, a word to put in its place, or noise. */
    record Phrase(Pattern pattern, int length, Feature feature, String value) {
    }

    private static final Pattern CJK = Pattern.compile("[\\u3040-\\u30ff\\u3400-\\u9fff]");

    private final List<Phrase> phrases;
    private final Set<String> modelWords;
    private final Map<Feature, Set<Set<String>>> alike;
    private final List<Phrase> kinds;
    private final Map<String, String> colors;

    private Dictionary(List<Phrase> phrases, List<Phrase> kinds, Set<String> modelWords, Map<Feature, Set<Set<String>>> alike, Map<String, String> colors) {
        this.colors = colors;
        this.phrases = phrases;
        this.kinds = kinds;
        this.modelWords = modelWords;
        this.alike = alike;
    }

    public static Dictionary parse(List<String> lines) {
        List<Phrase> phrases = new ArrayList<>();
        List<Phrase> kinds = new ArrayList<>();
        Set<String> modelWords = new HashSet<>();
        Map<Feature, Set<Set<String>>> alike = new HashMap<>();
        Map<String, String> colors = new HashMap<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("alike ")) {
                String[] w = line.split("\\s+");
                alike.computeIfAbsent(Feature.valueOf(w[1]), k -> new HashSet<>()).add(Set.of(w[2], w[3]));
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException("dictionary line without '=': " + line);
            }
            String[] head = line.substring(0, eq).strip().split("\\s+");
            if (head[0].equals(Feature.COLOR.name())) {
                colors.putIfAbsent(head[1], line.substring(eq + 1).split("\\|")[0].strip());
            }
            for (String written : line.substring(eq + 1).split("\\|")) {
                String text = normal(written);
                if ("model".equals(head[0])) {
                    modelWords.add(text);
                } else {
                    ("kind".equals(head[0]) ? kinds : phrases).add(phrase(text, head));
                }
            }
        }
        phrases.sort(Comparator.comparingInt(Phrase::length).reversed());      // «extra soft» before «soft»
        kinds.sort(Comparator.comparingInt(Phrase::length).reversed());        // «mouse pad» before «mouse»
        return new Dictionary(List.copyOf(phrases), List.copyOf(kinds), Set.copyOf(modelWords), Map.copyOf(alike), Map.copyOf(colors));
    }

    List<Phrase> phrases() {
        return phrases;
    }

    /** Read apart from the rest: the words stay where they are and take part in everything else as before. */
    Set<String> kinds(String written) {
        Set<String> out = new HashSet<>();
        String rest = written;
        for (Phrase p : kinds) {
            String without = p.pattern().matcher(rest).replaceAll(" ");
            if (!without.equals(rest)) {
                out.add(p.value());
                rest = without;
            }
        }
        return out;
    }

    /** A value as a person says it: «серый», not GREY. */
    String word(Feature f, String value) {
        return f != Feature.COLOR ? NewCards.word(f, value)
                : java.util.Arrays.stream(value.split("\\+")).map(c -> colors.getOrDefault(c, c)).collect(java.util.stream.Collectors.joining(" + "));
    }

    /** The part of an option that names the colour, in its own words: «чёрный» of «чёрный / Soft»; null — none. */
    String color(String option) {
        for (String part : option.split("[,/;|·]")) {
            String text = normal(part);
            java.util.regex.Matcher m = first(text, true);
            if (m != null) {
                return first(m.replaceFirst(" "), false) == null ? part.strip() : m.group();
            }
        }
        return null;
    }

    private java.util.regex.Matcher first(String text, boolean color) {
        return phrases.stream().filter(p -> p.feature() != null && (p.feature() == Feature.COLOR) == color).map(p -> p.pattern().matcher(text))
                .filter(java.util.regex.Matcher::find).findFirst().orElse(null);
    }

    boolean changesTheModel(String word) {
        return modelWords.contains(word);
    }

    /** Two values that may be one: a listed pair, or a two-coloured thing named by one of its colours. */
    boolean alike(Feature f, String a, String b) {
        Set<String> as = Set.of(a.split("\\+"));
        Set<String> bs = Set.of(b.split("\\+"));
        return as.containsAll(bs) || bs.containsAll(as) || alike.getOrDefault(f, Set.of()).contains(Set.of(a, b));
    }

    /** One way of writing: full-width digits and letters folded, lower case, one space, one apostrophe. */
    static String normal(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е')
                .replaceAll("[’`´ʼ]", "'").replaceAll("[\\s\\u00a0]+", " ").strip();
    }

    /** A Chinese word is found inside a run of characters; any other one only as whole words. */
    private static Phrase phrase(String text, String[] head) {
        String body = Pattern.quote(text).replace(" ", "\\E[ \\-]+\\Q");
        boolean inside = CJK.matcher(text).find();
        String regex = inside ? (Character.isLetter(text.charAt(0)) && text.charAt(0) < 128 ? "(?<![\\p{L}\\p{N}&&[^\\u3400-\\u9fff]])" : "") + body
                : "(?<![\\p{L}\\p{N}&&[^\\u3400-\\u9fff]])" + body + "(?![\\p{L}\\p{N}+&&[^\\u3400-\\u9fff]])";
        return switch (head[0]) {
            case "noise" -> new Phrase(Pattern.compile(regex), text.length(), null, "");
            case "word", "kind" -> new Phrase(Pattern.compile(regex), text.length(), null, head[1]);
            default -> new Phrase(Pattern.compile(regex), text.length(), Feature.valueOf(head[0]), head[1]);
        };
    }
}
