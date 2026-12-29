package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxHead;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrected;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCostChange;
import com.maxsolch.shop.procurement.domain.SupplyCards;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderTerms;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.domain.evidence.Feature;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney;
import com.maxsolch.shop.procurement.domain.evidence.Proof;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.QuestionCode;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the screens of the supplies get. Numbers of rows are strings, money is in minor units; whatever tells what we pay is null
 * without «Финансы» — the server leaves it out, the screen only shows a lock.
 */
public final class SupplyViews {

    /**
     * @param next    the cursor of the next page; null — the end
     * @param waiting all that wait for the one who looks: with the beginning of the whole list only, the items have them too
     * @param tabs    with the first page only
     */
    public record SupplyPageView(List<SupplyCard> items, String next, List<SupplyCard> waiting, SupplyTabs tabs) {
    }

    /** How many supplies each tab has, whatever is searched for. */
    public record SupplyTabs(int all, int waiting, int onTheWay, int received, int off) {
    }

    /**
     * One supply in the list.
     *
     * @param nextAction of a draft; null — fixed, {@code asks} tells the rest
     * @param asks      what it waits for from the one who looks; null — nothing
     * @param questions left in a draft
     * @param pictures  of the first products, {@code products} — how many different ones there are
     * @param shipment  null — not fixed yet
     * @param costs     null — hidden
     */
    public record SupplyCard(String id, Supply.Phase phase, Supply.Transport transport, String title, String supplier, SupplyStep nextAction,
                             SupplyWait asks, int questions, List<String> pictures, int products, SupplySums sums, SupplyShipment shipment,
                             SupplyCostMark costs, String owner, boolean deleted, Instant createdAt, Instant updatedAt) {
    }

    /** @param count things put aside, or questions */
    public record SupplyWait(SupplyTask.Kind kind, int count, Instant since, boolean overdue) {
    }

    /** @param due the bill of the delivery is waited for until then */
    public record SupplyCostMark(Supply.Freight freight, LocalDate due, boolean closed) {
    }

    /**
     * @param received     units of the order that came, the ones replaced by other goods too
     * @param costUahMinor of the goods after the discounts, without the delivery; null — hidden or not known yet
     */
    public record SupplySums(int lines, int units, int received, Long costUahMinor) {
    }

    /**
     * @param readRev changes while the pictures are read, though the version does not
     * @param rates   UAH for one unit, by currency
     * @param aside   some questions were put aside and may be asked again
     * @param shipment how it travels, {@code preorder} — may it be ordered; null — not fixed yet
     * @param closings what was given up, the undone ones too
     * @param restart  of the check of a draft; null — the check is over
     * @param mergedInto the supply its orders are in now; {@code merged} — supplies whose orders are here, the last one can be taken out
     */
    public record SupplyView(String id, long version, long readRev, Supply.Phase phase, Supply.Transport transport, String title, SupplyStep nextAction,
                             Set<Blocker> blockers, SupplySums sums, Map<SupplyEdit, String> fields, Map<String, String> rates,
                             List<SupplyOrder> orders, List<SupplyNewCard> cards, List<SupplyAsk> questions, boolean aside, SupplyRestart restart,
                             List<SupplyBoxHead> boxes, SupplyShipment shipment, SupplyPreorderTerms preorder, List<SupplyClosed> closings, String mergedInto,
                             List<String> merged, String batchId, String owner, boolean deleted,
                             boolean mayEdit, boolean finance, Instant createdAt, Instant updatedAt) {
    }

    /**
     * @param pictured there are pictures to begin anew from
     * @param said     there is something to take away, {@code typed} — lines typed by hand among it
     * @param former   the check that was before the last beginning can be brought back
     */
    public record SupplyRestart(boolean pictured, boolean said, int typed, boolean former) {
    }

    /** @param units by the number of the line, {@code lost} — their money was not given back */
    public record SupplyClosed(int id, Map<String, Integer> units, String reason, String by, Instant at, boolean undone, boolean lost) {
    }

    /** One order of a supplier, or pictures nothing was found on. */
    public record SupplyOrder(String id, SupplyDocument.State state, Map<SupplyEdit, String> fields, Map<Field, SupplyProof> proofs,
                              SupplyOrderMoney money, String sameAs, List<SupplyPicture> pictures, SupplyReadState reading,
                              List<SupplyPosition> positions) {
    }

    /** @param rate the order is counted by it now; null — hryvnias or not known yet */
    public record SupplyOrderMoney(String currency, String rate, Long goodsMinor, Long chargesMinor, Long payableMinor, List<SupplyAmount> amounts,
                                   List<InvoiceMoney.Problem> problems) {
    }

    /** @param belongs null — not known yet */
    public record SupplyAmount(String kind, String text, long amountMinor, String belongs) {
    }

    /** @param width of the picture turned the right way up */
    public record SupplyPicture(String fileId, String name, int width, int height) {
    }

    /**
     * @param done    looks of the AI that are over, of all
     * @param why     codes of what went wrong
     * @param compare a newer reading waits for a decision
     */
    public record SupplyReadState(boolean active, int done, int all, ReadingRound.End end, Set<String> why, boolean compare) {
    }

    /**
     * A card the supply will add, or an existing one that gets variants.
     *
     * @param values      what would be written now; {@code offered} — what the AI has, {@code previous} — before its last answer
     * @param typed       fields a person has the last word about
     * @param missing     what it cannot be shown without
     * @param sameTitle   the shop already has a card of this name, or another new card has it
     * @param otherGoods  the AI has described something else than the person named, nothing of it is taken: prepare the card again
     * @param suggestedMinor by the rule of the shop from the dearest variant; null — hidden or not known
     */
    public record SupplyNewCard(String key, String productId, List<SupplyCardLine> lines, Map<SupplyEdit, String> values, Set<SupplyEdit> typed,
                                Map<SupplyEdit, String> offered, Map<SupplyEdit, String> previous, SupplyCards.State state, String job, String error,
                                List<String> sources, String notes, Set<SupplyEdit> missing, boolean sameTitle, boolean otherGoods, Long suggestedMinor) {
    }

    /** @param variant null — the card has no variants */
    public record SupplyCardLine(String lineId, String key, String variant) {
    }

    /**
     * @param differences what the order says and the card contradicts; empty — nothing
     * @param doubts      words only one of them has
     * @param before      it was chosen for the same words in a former order
     */
    public record SupplyCandidate(SupplyShopCard card, Set<String> differences, Set<String> doubts, boolean before) {
    }

    /**
     * @param link  chosen, to be created or not chosen
     * @param fresh what choosing «a new one» sends; null — not clear whether it is a card or a variant
     * @param cameFrom the supply it was bought with; {@code wentTo} — the one its units are expected in
     */
    public record SupplyPosition(String id, String key, SupplyLine.State state, String title, String titleRu, String variant, String variantRu,
                                 Integer qty, int received, int replaced, int closed, SupplyPrice price, SupplyLine.Link link, SupplyShopCard card,
                                 List<SupplyShopCard> fit, List<SupplyShopCard> near, String fresh, Map<Field, SupplyProof> proofs, List<SupplyPlace> places,
                                 Map<SupplyEdit, String> fields, String cameFrom, String wentTo) {
    }

    /** In the currency of the order, the last one in UAH. */
    public record SupplyPrice(Long unitMinor, Long grossMinor, long discountMinor, Long netMinor, Long netUahMinor) {
    }

    /**
     * An execution of the shop.
     *
     * @param value   what choosing it sends
     * @param missing what the card says and the line does not
     * @param close   the name itself is alike, not only the brand
     */
    public record SupplyShopCard(String value, String productId, String variantId, String title, String variant, String picture, long priceMinor,
                                 Long compareAtMinor, boolean active, boolean archived, int stock, Set<Feature> missing, boolean close) {
    }

    public record SupplyProof(Proof.Status status, String rule, List<String> conflicts) {
    }

    /** Ten-thousandths of the picture turned the right way up. */
    public record SupplyPlace(String documentId, String fileId, int left, int top, int right, int bottom) {
    }

    /**
     * @param hidden it is about what we pay: somebody with «Финансы» must answer, the words are not shown
     */
    public record SupplyAsk(String id, String fingerprint, QuestionCode code, String scope, Field field, boolean hidden, String reason, String prompt,
                            Question.Answer answer, List<Question.Choice> choices, List<SupplyPlace> places, String consequence) {
    }

    /** What the newer reading of some pictures would change. */
    public record SupplyComparison(List<SupplyDifference> differences) {
    }

    /** @param was null — a line that was not there; {@code becomes} null — a line that would go away */
    public record SupplyDifference(String title, String variant, Field field, String was, String becomes) {
    }

    public record SupplyHistoryPage(List<SupplyEntry> items, String next) {
    }

    /**
     * @param reversible «Отменить» may be offered
     * @param costs      what was done to the expenses; null — nothing, or hidden
     * @param correction of what was received; null — none, or hidden
     */
    public record SupplyEntry(String id, long version, String type, String by, Instant at, String reason, String note, List<SupplyWord> said,
                              List<String> added, List<String> removed, boolean reversible, SupplyCostChange costs, SupplyCorrected correction) {
    }

    /** @param hidden the values tell what we pay */
    public record SupplyWord(String scope, Field field, String was, String becomes, boolean hidden) {
    }

    public record SupplyAddress(String id) {
    }

    private SupplyViews() {
    }
}
