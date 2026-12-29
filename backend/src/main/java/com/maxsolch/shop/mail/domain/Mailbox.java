package com.maxsolch.shop.mail.domain;

import java.util.Objects;

/** The mailbox the shop writes from: its address and the «app password» of the account. */
public record Mailbox(String address, String password) {

    /** The longest app password of the known mail services is far below it. */
    private static final int MAX_PASSWORD = 128;

    public Mailbox {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(password, "password");
    }

    /** Google shows the password in groups of four letters, copied with (no-break) spaces; null when it cannot be one. */
    public static String password(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\s\\u00a0\\u202f\\u200b]", "");
        return s.isEmpty() || s.length() > MAX_PASSWORD ? null : s;
    }

    /** Without the password: a record prints all its fields. */
    @Override
    public String toString() {
        return "Mailbox[" + address + "]";
    }
}
