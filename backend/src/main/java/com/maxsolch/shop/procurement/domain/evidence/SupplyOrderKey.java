package com.maxsolch.shop.procurement.domain.evidence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * The identity of a supplier's order: the supplier and the order number without its punctuation. V120 computes the same
 * key in SQL for the imported documents, so an old order uploaded again is found — change both or none.
 */
public final class SupplyOrderKey {

    private SupplyOrderKey() {
    }

    /** null when there is nothing to compare by: no supplier, or no letters and digits in the number. */
    public static byte[] of(Long supplierId, String orderNo) {
        if (supplierId == null || orderNo == null) {
            return null;
        }
        String bare = orderNo.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "");
        return bare.isEmpty() ? null : sha256("v1|" + supplierId + "|" + bare);
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
