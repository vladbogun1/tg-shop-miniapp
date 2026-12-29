package com.maxsolch.shop.catalog.app;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Quick edit of the product list: the price, nothing else. {@code expectedPriceMinor} is what the admin saw when he
 * started editing: a price that moved since makes the call fail with 409 instead of overwriting it.
 */
public record ProductQuickEditRequest(
        /** New price in minor units. */
        @Positive Long priceMinor,
        /** The price the admin saw; {@code null} = no check. */
        @PositiveOrZero Long expectedPriceMinor,
        /** Not edited here: a page opened before the stock left the list may send one, see {@link ProductUpsertRequest#stock()}. */
        @PositiveOrZero Integer stock) {
}
