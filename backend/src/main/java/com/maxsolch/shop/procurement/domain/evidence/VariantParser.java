package com.maxsolch.shop.procurement.domain.evidence;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes a name apart: sizes and set sizes are read by their form, known phrases become features, what is left is the
 * model and other words. Works on the ORIGINAL text of the document: a translation never takes part in matching.
 */
public final class VariantParser {

    /** A lot of one («1 шт. KZ Premium») is how a marketplace sells, not the size of a set. */
    private static final Pattern ONE_PIECE = Pattern.compile("(?<![\\p{N}.,])1\\s*(?:pcs?|шт(?!\\p{L}))\\.?");
    /** «20粒装», «120键», «15 клавиш», «120-клавиш», «40 шт», «20 pcs». */
    private static final Pattern SET_SIZE = Pattern.compile(
            "(?<![\\p{N}.,])(\\d{1,3})[\\s-]*(?:粒装|粒|颗装|颗|键|клавиш\\p{L}*|клавіш\\p{L}*|keys?|pcs|шт(?!\\p{L}))\\.?");
    /** «490*420», «490x420x4mm», «49 × 42 см»; the thickness is not told apart. */
    private static final Pattern SIZE = Pattern.compile(
            "(?<![\\p{N}.,])(\\d{2,4})\\s*[*x×х]\\s*(\\d{2,4})(?:\\s*[*x×х]\\s*\\d(?:[.,]\\d)?)?\\s*(?:(mm|cm|мм|см)(?!\\p{L}))?");
    /** «2.0», «3.0» of a model; not «2.4g», not «4.0 mm». */
    private static final Pattern GENERATION = Pattern.compile(
            "(?<![\\p{N}.,])(\\d\\.0)(?![\\p{N}.]|\\s*(?:mm|мм|g|ghz|ггц|г)(?!\\p{L}))");
    /** «8 khz», «256k», «4mm», «49g», «3955», «3.8»: characteristics, never a model. */
    private static final Pattern MEASURE = Pattern.compile(
            "(?<![\\p{L}\\p{N}.,&&[^\\u3400-\\u9fff]])(?:\\d+(?:[.,]\\d+)?\\s?(?:khz|ghz|hz|mah|dpi|mm|мм|cm|см|кгц|ггц|гц|g|г|k|к)(?![\\p{L}\\p{N}])|\\d+[.,]\\d+|\\d{4,})");
    /** Letters with the number that follows them, glued or not («titan 75» = «titan75»), or a lone word or number. */
    private static final Pattern WORD = Pattern.compile("([a-z]+)([ -]?)(\\d+)|([\\p{L}&&[^\\u3040-\\u30ff\\u3400-\\u9fff]]+)( *\\+)?|(\\d+)");
    /** The end of a clipped text with the scrap of the word it cut: «ATTACK SH...», «白3955…». */
    private static final Pattern CLIPPED = Pattern.compile("[\\p{L}\\p{N}&&[^\\u3400-\\u9fff]]*(?:\\.{3}|…)");
    /** Stands for the clipped end: nobody knows what was there, so nothing is chosen automatically. */
    static final String CLIPPED_WORD = "…";

    private final Dictionary dictionary;

    public VariantParser(Dictionary dictionary) {
        this.dictionary = dictionary;
    }

    /** A document line: the option the buyer chose decides, the title only adds what the option is silent about. */
    public ParsedVariant line(String titleOriginal, String optionOriginal) {
        ParsedVariant title = parse(titleOriginal, false);
        return optionOriginal == null || optionOriginal.isBlank() ? title : parse(optionOriginal, true).over(title);
    }

    /** A product of the shop with one of its variants; two values of a feature in it are a conflict of the card. */
    public ParsedVariant offer(String productTitle, String variantName) {
        ParsedVariant product = parse(productTitle, true);
        if (variantName == null || variantName.isBlank()) {
            return product;
        }
        ParsedVariant variant = parse(variantName, true);
        Map<Feature, String> f = new HashMap<>(product.features());
        Set<Feature> unclear = ParsedVariant.union(product.unclear(), variant.unclear());
        variant.features().forEach((k, v) -> {
            String was = f.put(k, v);
            if (was != null && !was.equals(v)) {
                unclear.add(k);
            }
        });
        return new ParsedVariant(ParsedVariant.union(product.model(), variant.model()),
                ParsedVariant.union(product.words(), variant.words()), Set.of(), f, unclear,
                ParsedVariant.union(product.kinds(), variant.kinds()));
    }

    /** @param chosen the text names one thing: two colours in it are a two-coloured product, not a choice of colours */
    private ParsedVariant parse(String text, boolean chosen) {
        if (text == null || text.isBlank()) {
            return new ParsedVariant(Set.of(), Set.of(), Set.of(), Map.of(), Set.of(), Set.of());
        }
        Map<Feature, Set<String>> found = new EnumMap<>(Feature.class);
        String written = Dictionary.normal(text);
        StringBuilder rest = new StringBuilder(written);
        cut(rest, CLIPPED, m -> "");
        cut(rest, ONE_PIECE, m -> "");
        cut(rest, SIZE, m -> add(found, Feature.SIZE, size(m)));
        cut(rest, SET_SIZE, m -> add(found, Feature.SET_SIZE, m.group(1)));
        cut(rest, GENERATION, m -> add(found, Feature.GENERATION, m.group(1)));
        for (Dictionary.Phrase p : dictionary.phrases()) {
            cut(rest, p.pattern(), m -> p.feature() == null ? p.value() : add(found, p.feature(), p.value()));
        }
        cut(rest, MEASURE, m -> "");
        Set<String> model = new LinkedHashSet<>();
        Set<String> words = new LinkedHashSet<>();
        words(rest, model, words);
        if (CLIPPED.matcher(written).find()) {
            words.add(CLIPPED_WORD);
        }
        Map<Feature, String> one = new HashMap<>();
        Set<Feature> unclear = new HashSet<>();
        found.forEach((f, values) -> {
            if (values.size() == 1 || (f == Feature.COLOR && chosen)) {
                one.put(f, String.join("+", values));
            } else {
                unclear.add(f);
            }
        });
        return new ParsedVariant(model, words, Set.of(), one, unclear, dictionary.kinds(written));
    }

    /**
     * «x11prov2» = x11, pro, v2; «r68he» = r68, he; «titan75turbo» = titan75, turbo. A code, a modifier and one or
     * two letters glued to a code («v6s») belong to the model; any other word may be a brand, an advert or a colour code.
     */
    private void words(CharSequence text, Set<String> model, Set<String> words) {
        Matcher m = WORD.matcher(text);
        int codeEnd = -1;
        while (m.find()) {
            if (m.group(3) != null) {
                String letters = m.group(1);
                String head = modifierBefore(letters);
                if (head != null) {
                    model.add(head);
                    letters = letters.substring(head.length());
                }
                model.add(letters + m.group(3));
                codeEnd = m.end();
            } else if (m.group(6) != null) {
                model.add(m.group(6));
            } else {
                String w = m.group(4) + (m.group(5) == null ? "" : "+");
                boolean latin = m.group(4).chars().allMatch(c -> c < 128);
                (latin && (m.group(5) != null || (w.length() <= 2 && m.start() == codeEnd) || dictionary.changesTheModel(w)) ? model : words).add(w);
            }
        }
    }

    /** «prov» in «prov2» = «pro» and a code «v2»; «ev» in «ev63» is just a code. */
    private String modifierBefore(String letters) {
        for (int n = letters.length() - 1; n >= 2; n--) {
            if (dictionary.changesTheModel(letters.substring(0, n)) && letters.length() - n == 1) {
                return letters.substring(0, n);
            }
        }
        return null;
    }

    /** Millimetres; a mat in centimetres is brought to them. */
    private static String size(Matcher m) {
        int a = Integer.parseInt(m.group(1));
        int b = Integer.parseInt(m.group(2));
        boolean cm = "cm".equals(m.group(3)) || "см".equals(m.group(3)) || (m.group(3) == null && a < 100 && b < 100);
        int k = cm ? 10 : 1;
        return Math.max(a, b) * k + "x" + Math.min(a, b) * k;
    }

    private static String add(Map<Feature, Set<String>> found, Feature f, String value) {
        found.computeIfAbsent(f, k -> new TreeSet<>()).add(value);
        return "";
    }

    /** Every match is replaced (by blanks or by the word it stands for), so a shorter phrase does not find a part of it. */
    private static void cut(StringBuilder text, Pattern p, Function<Matcher, String> replacement) {
        Matcher m = p.matcher(text.toString());
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (m.find()) {
            out.append(text, from, m.start()).append(' ').append(replacement.apply(m)).append(' ');
            from = m.end();
        }
        if (from > 0) {
            out.append(text, from, text.length());
            text.setLength(0);
            text.append(out);
        }
    }
}
