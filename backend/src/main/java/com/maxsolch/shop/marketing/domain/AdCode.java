package com.maxsolch.shop.marketing.domain;

import java.util.Random;
import java.util.regex.Pattern;

/** The code of an ad link: 8 characters that cannot be confused when read aloud (no 0/o, 1/i/l). */
public final class AdCode {

    private static final String ALPHABET = "23456789abcdefghjkmnpqrstuvwxyz";
    private static final int LENGTH = 8;
    private static final Pattern VALID = Pattern.compile("[a-z0-9]{4,16}");

    private AdCode() {
    }

    public static String next(Random random) {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** The code as sent by a browser, lower-cased; null when it cannot be one of ours. */
    public static String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String c = raw.trim().toLowerCase(java.util.Locale.ROOT);
        return VALID.matcher(c).matches() ? c : null;
    }
}
