package com.maxsolch.shop.preorder.domain;

/** What happened to the queues, published inside the transaction. What people are told is {@link PreorderNotice}. */
public final class PreorderEvents {

    private PreorderEvents() {
    }

    /** Holds of a product changed (given or released): the catalog shows stock minus holds. */
    public record HoldsChanged(String productSlug) {
    }
}
