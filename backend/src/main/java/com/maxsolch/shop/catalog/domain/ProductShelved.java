package com.maxsolch.shop.catalog.domain;

import java.util.UUID;

/**
 * A card was shown or hidden from a supply.
 *
 * @param why where from, for the journal
 */
public record ProductShelved(UUID productId, boolean shown, long adminId, String why) {
}
