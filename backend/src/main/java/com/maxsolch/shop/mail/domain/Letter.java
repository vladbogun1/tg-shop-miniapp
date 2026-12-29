package com.maxsolch.shop.mail.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One letter ready to be sent: the HTML page and the same thing as plain text.
 *
 * @param to one address
 */
public record Letter(String to, String subject, String html, String text) {

    /** Longest address the SMTP protocol allows. */
    public static final int MAX_ADDRESS = 254;
    private static final Pattern ADDRESS =
            Pattern.compile("[a-z0-9._%+'-]{1,64}@(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24}");

    /** The file sent with a letter (a receipt). */
    public record Attachment(String fileName, String contentType, byte[] bytes) {
    }

    /** The address as we store it (trimmed, lower case), or null when it cannot be one. */
    public static String address(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        boolean ok = s.length() <= MAX_ADDRESS && ADDRESS.matcher(s).matches()
                && !s.startsWith(".") && !s.contains("..") && !s.contains(".@");
        return ok ? s : null;
    }

    /** {@code vlad@gmail.com} → {@code v***@gmail.com}: enough for the owner to recognise it. */
    public static String mask(String address) {
        int at = address == null ? -1 : address.indexOf('@');
        return at < 1 ? "***" : address.charAt(0) + "***" + address.substring(at);
    }
}
