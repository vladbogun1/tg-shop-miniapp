package com.maxsolch.shop.catalog.app;

import org.springframework.lang.Nullable;

import java.util.Map;

/** What the catalog needs to know about pre-order queues; implemented by the preorder module. */
public interface ProductQueues {

    /** A product leaves sale: its queues are closed. */
    void closeFor(byte[] productId);

    /** Somebody waits for (or has units kept of) this very line; {@code variantId} null — the product without a variant. */
    boolean wanted(byte[] productId, @Nullable byte[] variantId);

    /** Product id to {people, units} waiting for it. */
    Map<String, int[]> waitingByProduct();
}
