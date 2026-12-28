package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What the screens of the receiving get. */
public final class SupplyBoxViews {

    private SupplyBoxViews() {
    }

    /** @param putAside things of the box that wait for a decision */
    public record SupplyBoxHead(String id, int no, SupplyBox.State state, Instant receivedAt, Instant postedAt, int accepted, int damaged, int putAside) {
    }

    /** The blind list: nothing here tells how many are expected, what they cost or how many the shop has. */
    public record SupplySheet(String id, int no, Instant receivedAt, List<SupplySheetRow> rows) {
    }

    /**
     * @param words what the supplier calls it
     * @param marks lines of the order bought at different prices: the units are told apart by the marks of the supplier
     */
    public record SupplySheetRow(String goods, String title, String variant, String picture, List<String> words, Integer counted, Integer again,
                                 int damaged, List<SupplySheetMark> marks) {
    }

    public record SupplySheetMark(String lineId, String words, Integer counted) {
    }

    /**
     * @param counted null takes the row away: «not counted» is not zero
     * @param again   the second count, only when it is asked for
     * @param marked  by the id of the line
     * @param title   of a thing that is not in the catalogue; its {@code goods} is «?» and any id
     */
    public record SupplyCount(String goods, String title, Integer counted, Integer again, Integer damaged, Map<Long, Integer> marked) {
    }

    /**
     * What the receiving will do.
     *
     * @param recount goods to count once more, without the reason; while there are any, nothing else is told and there is no token
     */
    public record SupplyReceiptPreview(String token, Instant expiresAt, List<String> recount, int accepted, int putAside, int waiting, int pricesLeft,
                                       List<SupplyReceiptRow> rows) {
    }

    /** @param price null — nothing of it goes on the shelf */
    public record SupplyReceiptRow(String goods, String title, String variant, String picture, boolean shown, ReceiptPlan.State state, Integer counted,
                                   int accepted, int damaged, int putAside, int waiting, int stockBefore, int stockAfter, int heldPeople, int heldQty,
                                   int notified, int free, SupplyReceiptPrice price) {
    }

    /**
     * @param seen           goes back with the decision: it is refused when the price or the purchase is another one by then
     * @param suggestedMinor null — without «Финансы», or the goods are free
     * @param unitMinor      the purchase of the dearest unit; null — without «Финансы»
     * @param fresh          the card was made for this supply: its price is the one typed at the check, or none
     * @param holders        people with a hold will pay the new price
     */
    public record SupplyReceiptPrice(String seen, long priceMinor, Long compareAtMinor, Long suggestedMinor, Long unitMinor, boolean fresh, int holders,
                                     SupplyPriceDecision decision) {
    }

    /** @param way null — without «Финансы»: a price by the purchase tells the purchase */
    public record SupplyPriceDecision(long priceMinor, Way way, String by, Instant at) {
    }

    /** @param priceMinor only of a typed price */
    public record SupplyPriceChoice(String goods, Way way, Long priceMinor, String seen) {
    }

    public record SupplyBoxResult(String id, int no, SupplyBox.State state, Instant receivedAt, Instant postedAt, String postedBy,
                                  List<SupplyPosted> rows, List<SupplyPutAside> putAside) {
    }

    public record SupplyPosted(String goods, String title, String variant, String picture, int accepted, int damaged, int waiting, int stockBefore,
                               int stockAfter, long priceBeforeMinor, long priceAfterMinor, Long compareAtAfterMinor, int heldPeople, int heldQty,
                               int notified) {
    }

    public record SupplyPutAside(int id, String goods, String title, String variant, String picture, Discrepancies.Kind kind, int qty, int damaged,
                                 Integer again) {
    }
}
