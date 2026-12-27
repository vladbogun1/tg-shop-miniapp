package com.maxsolch.shop.notification.app;

import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.maxsolch.shop.platform.util.Texts.escHtml;

/**
 * A chat message quoted in a bot DM (Telegram HTML). Payment details and parcel numbers become {@code <code>}: one tap
 * copies them, without the spaces they were typed with. A long message is cut between such numbers, never inside one:
 * half an IBAN is worse than none. The apps' counterpart is {@code packages/core/src/chat-text.ts}.
 */
public final class ChatQuote {

    /** Payment details with the purpose take 300–500 characters; Telegram's own limit is 4096. */
    static final int MAX = 1000;

    /** A link is matched only to be left alone (it may contain digits). */
    private static final Pattern PART = Pattern.compile(
            "(?<link>https?://\\S+)"
                    + "|(?<iban>(?<![\\p{L}\\d])UA[ \\u00a0]?\\d{2}(?:[ \\u00a0]?\\d){25}(?![\\p{L}\\d]))"
                    + "|(?<card>(?<![\\p{L}\\d+])\\d{4}(?:[ \\u00a0-]?\\d{4}){3}(?![\\p{L}\\d]))"
                    + "|(?<ttn>(?<![\\p{L}\\d+])(?:20|59)(?:[ \\u00a0-]?\\d){12}(?![\\p{L}\\d]))"
                    + "|(?<code>(?<![\\p{L}\\d+#])(?!0)(?:\\d{8}|\\d{10})(?![\\p{L}\\d]))",
            Pattern.CASE_INSENSITIVE);

    private ChatQuote() {
    }

    /** {@code <blockquote>…</blockquote>} with a line break after it; empty for a blank message. */
    public static String html(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return "<blockquote>" + body(text.strip().replaceAll("\\n{3,}", "\n\n")) + "</blockquote>\n";
    }

    private static String body(String text) {
        StringBuilder out = new StringBuilder();
        Matcher m = PART.matcher(text);
        int done = 0;
        while (m.find()) {
            if (m.end() > MAX - 1 && text.length() > MAX) {
                break;
            }
            String code = copyable(m);
            if (code != null) {
                out.append(escHtml(text.substring(done, m.start()))).append("<code>").append(code).append("</code>");
                done = m.end();
            }
        }
        if (text.length() <= MAX) {
            return out.append(escHtml(text.substring(done))).toString();
        }
        int end = cutAt(text);
        return out.append(escHtml(text.substring(done, end))).append('…').toString();
    }

    /** Where a long text ends: before the number or link the limit falls into, and not between two surrogates. */
    private static int cutAt(String text) {
        int end = MAX - 1;
        Matcher m = PART.matcher(text);
        while (m.find() && m.start() < end) {
            if (m.end() > end && m.group("link") == null) {
                return m.start();
            }
        }
        return Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end;
    }

    /** What the tap copies, or null when it is not a number worth copying. */
    private static String copyable(Matcher m) {
        if (m.group("link") != null) {
            return null;
        }
        String value = m.group().replaceAll("[\\s\\u00a0-]", "").toUpperCase(Locale.ROOT);
        if (m.group("iban") != null) {
            return ibanValid(value) ? value : null;
        }
        if (m.group("card") != null) {
            return luhnValid(value) ? value : null;
        }
        return value;
    }

    private static boolean ibanValid(String iban) {
        StringBuilder digits = new StringBuilder();
        (iban.substring(4) + iban.substring(0, 4)).chars().forEach(c -> digits.append(Character.digit(c, 36)));
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    private static boolean luhnValid(String card) {
        int sum = 0;
        for (int i = 0; i < card.length(); i++) {
            int d = Character.digit(card.charAt(i), 10) * (i % 2 == 0 ? 2 : 1);
            sum += d > 9 ? d - 9 : d;
        }
        return sum % 10 == 0;
    }
}
