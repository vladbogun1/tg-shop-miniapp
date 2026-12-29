package com.maxsolch.shop.mail.domain;

import java.util.Objects;

/** Who the shop writes as through Resend: an address on the domain confirmed there, and the API key. */
public record ResendSender(String address, String key) {

    /** Why Resend did not take a letter. */
    public enum Problem { QUOTA, KEY, DOMAIN, OTHER }

    public ResendSender {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(key, "key");
    }

    /** Without the key: a record prints all its fields. */
    @Override
    public String toString() {
        return "ResendSender[" + address + "]";
    }
}
