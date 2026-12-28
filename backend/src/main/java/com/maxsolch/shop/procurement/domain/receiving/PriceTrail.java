package com.maxsolch.shop.procurement.domain.receiving;

import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Tag;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The retail prices a supply left in the shop, oldest first. When some of its receipts are taken back, the price before them returns —
 * unless anybody has changed or confirmed the price since: every decision, also to keep it, makes a new version of the price.
 */
public record PriceTrail(List<Step> steps) {

    /**
     * @param decision its number in the box; 0 — the receiving of the box itself
     * @param after    the price it left, the same as before when it was kept
     */
    public record Step(long boxId, int decision, UUID productId, Instant at, Tag before, Tag after) {
    }

    /** @param gone what is taken back */
    public record Cut(List<Step> gone) {

        /** What is taken back had changed the price of the card. */
        public boolean changed(UUID product) {
            return gone.stream().anyMatch(s -> s.productId().equals(product) && s.before().priceMinor() != s.after().priceMinor());
        }

        /**
         * The price to put back; null — it stays as it is.
         *
         * @param now what the shop has
         */
        public Tag back(UUID product, Tag now) {
            Tag at = now;
            for (Step s : gone.reversed()) {
                if (!s.productId().equals(product)) {
                    continue;
                }
                if (!s.after().equals(at)) {
                    break;
                }
                at = s.before();
            }
            return at.version() == now.version() ? null : at;
        }
    }

    public static PriceTrail of(List<Step> all) {
        return new PriceTrail(all.stream().sorted(Comparator.comparing(Step::at).thenComparingInt(Step::decision)).toList());
    }

    public Cut without(Predicate<Step> which) {
        return new Cut(steps.stream().filter(which).toList());
    }
}
