package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Remembered;

import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * When the same words of the same supplier may choose a card by themselves: the goods came twice, in two different orders, were
 * the same execution both times, and at least once the goods themselves said so — a marking on the box, a serial number. One word
 * against it, and a person is asked again.
 */
public final class MemoryRule {

    private static final int ORDERS = 2;

    /**
     * A physical receipt under these words.
     *
     * @param order  the identity of the supplier's order; two boxes of one order are one observation
     * @param marked the execution was checked by the goods, not only by the document
     */
    public record Observed(UUID productId, UUID variantId, String order, boolean marked) {
    }

    /** What a person chose for these words in some order, received or not. */
    public record Chosen(UUID productId, UUID variantId) {
    }

    private MemoryRule() {
    }

    /** null — there is nothing to remember. Everything given here is later than the last revocation. */
    public static Remembered of(List<Observed> observed, List<Chosen> chosen) {
        if (observed.isEmpty()) {
            return null;
        }
        Chosen one = new Chosen(observed.getFirst().productId(), observed.getFirst().variantId());
        boolean same = observed.stream().allMatch(o -> one.equals(new Chosen(o.productId(), o.variantId()))) && chosen.stream().allMatch(one::equals);
        boolean proven = observed.stream().map(Observed::order).distinct().count() >= ORDERS && observed.stream().anyMatch(Observed::marked);
        return new Remembered(one.productId(), one.variantId(), same && proven);
    }

    /** The identity of the words of a supplier; null — nobody to remember it for, or no words. */
    public static byte[] key(Long supplierId, String title, String variant) {
        String words = ReviewInput.words(title, variant);
        return supplierId == null || words.length() <= 1 ? null : SupplyOrderKey.sha256("m1|" + supplierId + "|" + words);
    }

    static String hex(Long supplierId, String title, String variant) {
        byte[] k = key(supplierId, title, variant);
        return k == null ? null : hex(k);
    }

    public static String hex(byte[] key) {
        return HexFormat.of().formatHex(key);
    }
}
