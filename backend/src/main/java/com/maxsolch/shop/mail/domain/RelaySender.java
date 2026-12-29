package com.maxsolch.shop.mail.domain;

import java.util.Objects;

/** Who the shop writes as through a {@link Relay}: an address on the domain confirmed there, and the API key. */
public record RelaySender(String address, String key) {

    /** Why the service did not take a letter. */
    public enum Problem { QUOTA, KEY, DOMAIN, OTHER }

    public RelaySender {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(key, "key");
    }

    /** Without the key: a record prints all its fields. */
    @Override
    public String toString() {
        return "RelaySender[" + address + "]";
    }
}
