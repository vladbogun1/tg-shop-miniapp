package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.PriceGuard.Purchase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the review of a supply depends on, gathered beforehand: the same input always gives the same result.
 *
 * @param closer closer looks at single rows, by the key of the row
 * @param manual lines typed by hand, without a picture
 * @param rates  UAH per unit by currency; a currency that is not here has no rate yet
 * @param prices what is known about the price of an execution, by {@link Known#key}
 * @param sellers the suppliers of the shop by {@link #seller name}
 * @param memory which execution the same words of the same supplier meant before, by {@link MemoryRule#hex}
 * @param cards  keys of the new cards the AI has worked on
 */
public record ReviewInput(List<PageReadings> pages, Map<String, Reading.Block> closer, List<Overlap> overlaps, List<TypedLine> manual,
                          Facts facts, Map<String, BigDecimal> rates, List<ShopItem> offers, Map<String, Known> prices,
                          Map<String, Long> sellers, Map<String, Remembered> memory, java.util.Set<String> cards, OcrPage.Abilities can, LocalDate asOf) {

    public record PageReadings(String pageId, Reading.ReadPage a, Reading.ReadPage b, OcrPage ocr) {
    }

    /** The same strip of the paper on two pictures: from {@code from} to the end of the upper, up to {@code to} of the lower. */
    public record Overlap(String above, String below, int from, int to) {
    }

    /** @param documentKey the document it is added to; null — a document of its own */
    public record TypedLine(String key, String documentKey, String title, String variant) {
    }

    public record Known(Long retailMinor, List<Purchase> purchases) {
        public static String key(UUID productId, UUID variantId) {
            return variantId == null ? productId.toString() : productId + "/" + variantId;
        }
    }

    /** @param verified two physical receipts from different orders proved the link; otherwise it is only a hint */
    public record Remembered(UUID productId, UUID variantId, boolean verified) {
    }

    /** Only what is printed: how the pictures divide into orders must not change when a person corrects a line. */
    ReviewInput unanswered() {
        return new ReviewInput(pages, closer, overlaps, manual, Facts.NONE, rates, offers, prices, sellers, memory, cards, can, asOf);
    }

    /** How the names of the sellers are compared. */
    public static String seller(String name) {
        return name.strip().toLowerCase(java.util.Locale.ROOT);
    }

    /** For the key of the memory: the words of the supplier, whatever the spaces and the case. */
    public static String words(String title, String variant) {
        return Printed.text(title) + "|" + Printed.text(variant);
    }
}
