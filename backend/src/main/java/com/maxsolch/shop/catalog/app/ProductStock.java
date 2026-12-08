package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.Product;

import java.util.List;

/**
 * What the catalog needs from the stock ledger. Declared here, implemented by the inventory module, so that
 * the catalog does not depend on a module built on top of it.
 */
public interface ProductStock {

    /** The counter becomes exactly {@code units} (a hand edit): the variant's, or the product's when null. */
    void overwrite(Product product, com.maxsolch.shop.catalog.domain.ProductVariant variant, int units);

    /**
     * FIFO stock lots follow a stock typed by hand. Every raise must say where the units came from: without a
     * source (or with a count other than the raise) the call is refused with 400 {@code STOCK_SOURCE_REQUIRED} /
     * 409 {@code STOCK_SOURCE_MISMATCH}; a valid source prices the lot the raise makes.
     */
    void syncLots(Product product, List<StockRaise> raises);

    /**
     * Where units added by hand came from: {@code NEW} — a fresh purchase, {@code OLD} — the old stock found
     * (sells first), {@code OTHER} — anything else, explained in {@code note}; all three with the cost per unit.
     * {@code BATCH} — a line of an arrived batch (its cost). {@code units} is how many the admin confirmed in the
     * «Приход на склад» dialog.
     */
    record StockSource(String source, Integer units, Long purchaseMinor, Long extraMinor, Long batchItemId,
                       @jakarta.validation.constraints.Size(max = 200) String note) {

        public StockSource(String source, Integer units, Long purchaseMinor, Long extraMinor, Long batchItemId) {
            this(source, units, purchaseMinor, extraMinor, batchItemId, null);
        }
    }

    /** Units a stock edit put on the shelf: a variant (null = the product itself) and where they came from. */
    record StockRaise(com.maxsolch.shop.catalog.domain.ProductVariant variant, int units, StockSource source) {
    }

    /**
     * Lowering stock by hand needs a reason: without one (or "other" without a note) the call is refused with
     * 400 {@code STOCK_REASON_REQUIRED}; every drop leaves a write-off row valued at the current price.
     */
    void recordDrops(Product product, List<StockDrop> drops, String reason, String note);

    /** Units a stock edit took off the shelf: a variant (id + name) or, with nulls, the product itself. */
    record StockDrop(byte[] variantId, String variantName, int quantity) {
    }
}
