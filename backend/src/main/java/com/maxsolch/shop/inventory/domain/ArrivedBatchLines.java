package com.maxsolch.shop.inventory.domain;

/**
 * Batch lines units added by hand may be attached to («Приход на склад» → «Из поставки»). Declared here,
 * implemented by procurement, which owns the batches and sits above inventory.
 */
public interface ArrivedBatchLines {

    /** The line exists, belongs to this product (variant; null = none) and its batch has arrived. */
    boolean isArrivedLine(long batchItemId, byte[] productId, byte[] variantId);
}
