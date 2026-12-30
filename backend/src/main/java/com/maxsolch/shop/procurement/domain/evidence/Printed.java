package com.maxsolch.shop.procurement.domain.evidence;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is printed in a document, as exact values. Anything that can be read in two ways («1.234») is null: a person
 * is asked instead of a guess.
 */
public final class Printed {

    private static final String CURRENCY = "[¥￥$€₴元]|zł|rmb|cny|usd|eur|uah|pln|грн\\.?";
    private static final Pattern MONEY = Pattern.compile(
            "-?\\s*(?:(?:" + CURRENCY + ")\\s*)?-?\\s*(\\d{1,3}(?:[, ]\\d{3})+|\\d+)(?:[.,](\\d{1,2}))?\\s*(?:" + CURRENCY + ")?");
    private static final Pattern COUNT = Pattern.compile(
            "(?:数量|кол-во|qty)?\\s*[:.]?\\s*[x×х*]?\\s*(\\d{1,5})\\s*(?:件|个|套|шт\\.?|pcs\\.?)?");
    /** «… A...»: the first letter of a word the shop cut off; whether it is Latin or Cyrillic is not seen. */
    private static final Pattern CUT_LETTER = Pattern.compile("(?<![\\p{L}\\d])\\p{L}\\.{2,}$");
    private static final Pattern TOKENS = Pattern.compile("[a-z]+|\\d+(?:[.,]\\d+)?");

    private Printed() {
    }

    /** «12.30S»: on small pictures the dollar sign is read as a letter. */
    private static String dollar(String s) {
        return s.replaceAll("^s$|(?<=\\d[.,]\\d{2}) ?s$", "\\$");
    }

    /** Minor units, always without the sign (a discount is printed as «-¥20» and as «¥20»). */
    public static Long money(String s) {
        Matcher m = MONEY.matcher(dollar(plain(s)));
        if (!m.matches()) {
            return null;
        }
        String cents = m.group(2) == null ? "00" : (m.group(2) + "0").substring(0, 2);
        BigDecimal v = new BigDecimal(m.group(1).replaceAll("[, ]", "") + cents);
        return v.precision() > 15 ? null : v.longValueExact();
    }

    public static Integer count(String s) {
        Matcher m = COUNT.matcher(plain(s));
        if (!m.matches()) {
            return null;
        }
        int n = Integer.parseInt(m.group(1));
        return n > 0 ? n : null;
    }

    /** The currency of a sign or a code; a bare «¥» on a marketplace order is the yuan. */
    public static String currency(String s) {
        String t = dollar(plain(s));
        if (t.matches(".*(?:¥|元|rmb|cny).*")) {
            return "CNY";
        }
        if (t.matches(".*(?:₴|uah|грн).*")) {
            return "UAH";
        }
        if (t.matches(".*(?:€|eur).*")) {
            return "EUR";
        }
        if (t.matches(".*(?:zł|pln).*")) {
            return "PLN";
        }
        return t.matches(".*(?:\\$|usd).*") ? "USD" : null;
    }

    /** The same text whatever the spaces, the case, the width of the characters and the punctuation; «+» and «…» stay. */
    static String text(String s) {
        return plain(s).replace("...", "…").replaceAll("[^\\p{L}\\p{N}+…]", "");
    }

    /** The same option whichever of two like languages the reader took it for: «білий» and «білый», «чорний» and «черный». */
    static String option(String s) {
        return text(s).replaceAll("[іїы]", "и").replace("чо", "че");
    }

    /** Latin words and numbers of a name: two readings with the same ones name the same model. */
    static Set<String> codes(String s) {
        Set<String> out = new TreeSet<>();
        Matcher m = TOKENS.matcher(CUT_LETTER.matcher(plain(s)).replaceFirst(""));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    static String plain(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[\\s\\u00a0\\u202f]+", " ").trim();
    }
}
