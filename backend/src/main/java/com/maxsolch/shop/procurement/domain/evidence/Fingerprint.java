package com.maxsolch.shop.procurement.domain.evidence;

import java.util.HexFormat;

/** The identity of what an answer was given for: when the grounds change, the old answer no longer applies. */
final class Fingerprint {

    private Fingerprint() {
    }

    static String of(Object... parts) {
        StringBuilder s = new StringBuilder();
        for (Object p : parts) {
            String v = p instanceof Seen seen ? sorted(seen) : String.valueOf(p);
            s.append(v.length()).append(':').append(v).append('|');
        }
        return HexFormat.of().formatHex(SupplyOrderKey.sha256(s.toString()), 0, 16);
    }

    private static String sorted(Seen seen) {
        return new java.util.TreeMap<>(seen.by()).toString();
    }
}
