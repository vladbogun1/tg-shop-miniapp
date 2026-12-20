package com.maxsolch.shop.marketplace.domain;

/** How far the sync with a marketplace store goes ({@code marketplace_accounts.mode}). */
public enum MarketplaceMode {
    /** Nothing goes to the marketplace in the background. */
    OFF,
    /**
     * Read only: the store's orders and items are read and compared with ours; no order is created here, no stock or
     * status is written there. The safe first stage.
     */
    SHADOW
}
