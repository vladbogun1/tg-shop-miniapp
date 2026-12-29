package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.PreorderBatch.Distribution;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Whether customers may order the goods of a supply before they come, and who gets them when they do. */
public final class SupplyPreorderViews {

    /** NO_TERM — nobody knows when the goods come; NOTHING_SHOWN — none of the cards is in the shop with a price. */
    public enum SupplyPreorderRefusal { NO_TERM, NOTHING_SHOWN }

    /** @param holdHours how long units are kept for a person after they came */
    public record SupplyPreorderTerms(boolean enabled, Distribution distribution, int holdHours) {
    }

    /**
     * @param token  null — refused
     * @param people waiting for these goods already; they stay in the queue whatever is chosen
     */
    public record SupplyPreorderPreview(String token, Instant expires, SupplyPreorderTerms now, SupplyPreorderTerms next, List<SupplyPreorderRow> rows,
                                        int people, Set<SupplyPreorderRefusal> refused) {
    }

    /** @param shown customers see the card, so they can order it */
    public record SupplyPreorderRow(String goods, String title, String variant, String picture, int units, int people, boolean shown) {
    }

    private SupplyPreorderViews() {
    }
}
