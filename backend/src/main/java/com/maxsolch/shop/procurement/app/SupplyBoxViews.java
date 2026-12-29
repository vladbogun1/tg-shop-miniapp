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

    /**
     * The blind list: nothing here tells how many are expected, what they cost or how many the shop has.
     *
     * @param version of the supply these numbers are of
     */
    public record SupplySheet(String id, long version, int no, Instant receivedAt, List<SupplySheetRow> rows) {
    }

    /**
     * @param words what the supplier calls it
     * @param marks lines of the order bought at different prices: the units are told apart by the marks of the supplier
     * @param said  the whole count in one string, goes back as {@code expected}; empty — not counted
     */
    public record SupplySheetRow(String goods, String title, String variant, String picture, List<String> words, Integer counted, Integer again,
                                 int damaged, List<SupplySheetMark> marks, String said) {
    }

    public record SupplySheetMark(String lineId, String words, Integer counted) {
    }

    /**
     * @param counted null takes the row away: «not counted» is not zero
     * @param again   the second count, only when it is asked for
     * @param marked  by the id of the line
     * @param title   of a thing that is not in the catalogue; its {@code goods} is «?» and any id
     * @param expected what stood in the row: another number of another admin is not written over
     */
    public record SupplyCount(String goods, String title, Integer counted, Integer again, Integer damaged, Map<Long, Integer> marked, String expected) {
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

    /** @param shown the card was hidden and is in the shop since this box */
    public record SupplyPosted(String goods, String title, String variant, String picture, int accepted, int damaged, int waiting, int stockBefore,
                               int stockAfter, long priceBeforeMinor, long priceAfterMinor, Long compareAtAfterMinor, int heldPeople, int heldQty,
                               int notified, boolean shown) {
    }

    /**
     * @param left        whole units nobody has decided about, {@code leftDamaged} — broken ones
     * @param counted     false — the counts differ: how many there are comes first
     */
    public record SupplyPutAside(int id, String goods, String title, String variant, String picture, Discrepancies.Kind kind, int qty, int damaged,
                                 Integer again, boolean counted, int left, int leftDamaged, List<SupplyDecision> decisions) {
    }

    /**
     * @param goods      what it turned out to be; null — nothing went on the shelf
     * @param priceMinor the retail price it left
     */
    public record SupplyDecision(int id, Discrepancies.Action action, int qty, int damaged, String goods, String title, String variant, Long priceMinor,
                                 String note, String by, Instant at, boolean undone) {
    }

    /**
     * What to do with a thing that was put aside.
     *
     * @param item       its number in the box
     * @param qty        of a disputed thing that is counted — how many there really are
     * @param goods      the card of a thing the box did not know
     * @param lineId     the ordered line it is kept instead of
     * @param unitMinor  the purchase of one bought besides the order, UAH
     * @param extraMinor paid on top for all the replaced ones, UAH
     * @param note       where the money is seen from, why it is free, what the supplier said
     */
    public record SupplyResolution(long box, int item, Discrepancies.Action action, int qty, Integer damaged, String goods, Long lineId, Long unitMinor,
                                   Long extraMinor, String note) {
    }
}
