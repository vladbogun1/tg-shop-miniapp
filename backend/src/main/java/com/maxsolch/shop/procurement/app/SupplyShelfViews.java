package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductShelf.Lack;
import com.maxsolch.shop.catalog.domain.ShelfPlan;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The cards of a fixed supply and whether customers see them. */
public final class SupplyShelfViews {

    /** LATER — shown by itself when the goods come; UNDECIDED — LATER or KEEP_HIDDEN is taken back. */
    public enum SupplyShelfAction { SHOW, HIDE, LATER, KEEP_HIDDEN, UNDECIDED }

    public enum SupplyShelfRefusal {
        ALREADY,
        ARCHIVED,
        /** {@code missing} tells what of the card is not there */
        INCOMPLETE,
        /** nothing of it is expected in this supply */
        NOTHING_COMES,
        /** there is no decision to take back */
        NOT_DECIDED
    }

    /**
     * @param stock   on the shelf, {@code free} — of them nobody keeps
     * @param people  waiting or holding, {@code held} — units kept for them
     * @param coming  units this supply still expects
     * @param plan    null — nothing is decided
     * @param refused the actions that are not possible now and why; the others are
     */
    public record SupplyShelfCard(String productId, String title, String picture, boolean active, boolean archived, long priceMinor, int stock, int free,
                                  int people, int held, int coming, Set<Lack> missing, SupplyShelfPlan plan, Map<SupplyShelfAction, SupplyShelfRefusal> refused) {
    }

    /** @param reason null for LATER */
    public record SupplyShelfPlan(ShelfPlan.State state, String reason, String by, Instant at) {
    }

    /**
     * @param token   null — some card refuses, and so does the whole action
     * @param people  who will be told that the goods are gone
     * @param choices what may be done with them; empty — nothing to choose
     */
    public record SupplyShelfPreview(String token, Instant expires, List<SupplyShelfCard> cards, int people, Set<SupplyQueueAction> choices) {
    }

    private SupplyShelfViews() {
    }
}
