package com.maxsolch.shop.marketplace.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * How the shop reads one marketplace order at the shadow stage: which lines are linked to our SKUs and whether the
 * order could be taken. Orders with none of our items are skipped before this ({@link #ours}); one unlinked or
 * paused line in an order of ours makes the whole order a CONFLICT — an order is never taken in
 * part (stock, sum, waybill and margin would drift apart).
 *
 * @param state  {@link #SHADOW} or {@link #CONFLICT}
 * @param reason what to fix, for the admin; null when there is nothing
 * @param hash   sha-256 of what matters (status, sum, lines): an unchanged order is not written again
 */
public record ShadowReview(String state, String reason, String hash, List<Line> lines) {

    public static final String SHADOW = "SHADOW";
    public static final String CONFLICT = "CONFLICT";

    /** A purchase and the listing it maps to (null = not linked). */
    public record Line(RozetkaGateway.Purchase purchase, Long listingId) {
    }

    /** What the review needs of a listing. */
    public record ListingRef(long listingId, boolean active) {
    }

    /**
     * Whether the order is the shop's at all: at least one line is a linked item (active or paused). The cabinet may be
     * shared with another seller (ChiTech: Evgeny's laptops) — an order of only their items is not read or stored.
     */
    public static boolean ours(RozetkaGateway.Order order, Map<Long, ListingRef> listings) {
        return order.purchases().stream().anyMatch(p -> listings.containsKey(p.itemId()));
    }

    /** @param listings listings of the account by the marketplace item id */
    public static ShadowReview of(RozetkaGateway.Order order, Map<Long, ListingRef> listings) {
        List<Line> lines = new ArrayList<>();
        List<String> unlinked = new ArrayList<>();
        List<String> paused = new ArrayList<>();
        List<RozetkaGateway.Purchase> purchases = new ArrayList<>(order.purchases());
        purchases.sort(Comparator.comparingLong(RozetkaGateway.Purchase::id));
        for (RozetkaGateway.Purchase p : purchases) {
            ListingRef ref = listings.get(p.itemId());
            lines.add(new Line(p, ref == null ? null : ref.listingId()));
            if (ref == null) {
                unlinked.add(label(p));
            } else if (!ref.active()) {
                paused.add(label(p));
            }
        }
        String reason = null;
        if (purchases.isEmpty()) {
            reason = "в заказе нет строк";
        } else if (!unlinked.isEmpty()) {
            reason = "не привязаны к товарам магазина: " + String.join(", ", unlinked);
        } else if (!paused.isEmpty()) {
            reason = "синхронизация на паузе: " + String.join(", ", paused);
        }
        return new ShadowReview(reason == null ? SHADOW : CONFLICT, reason, hash(order, lines), List.copyOf(lines));
    }

    private static String label(RozetkaGateway.Purchase p) {
        String name = p.name() == null || p.name().isBlank() ? "товар" : p.name();
        return name + " (#" + p.itemId() + ")";
    }

    static String hash(RozetkaGateway.Order order, List<Line> lines) {
        StringBuilder sb = new StringBuilder()
                .append(order.status()).append('|').append(order.statusGroup()).append('|').append(order.totalMinor());
        for (Line l : lines) {
            RozetkaGateway.Purchase p = l.purchase();
            sb.append('|').append(p.id()).append(':').append(p.itemId()).append(':').append(p.quantity())
                    .append(':').append(p.priceMinor()).append(':').append(l.listingId());
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
