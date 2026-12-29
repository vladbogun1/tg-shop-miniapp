package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Why a command of a supply is refused; the text of each is {@code error.supply.<NAME>}. The screens branch on the code. */
public enum SupplyError implements ErrorCode {

    NOT_FOUND,
    /** no key of the command: a repeat could not be told from a new one */
    KEY_REQUIRED,
    VERSION_REQUIRED,
    VERSION_CONFLICT,
    /** the field itself was changed by somebody else */
    VALUE_CHANGED,
    IDEMPOTENCY_REUSED,
    WRONG_PHASE,
    /** the check has something left to answer */
    OPEN_QUESTIONS,
    /** a new card would have the name of another one; {@code cards} — which */
    SAME_TITLE,
    BUSY,
    VALIDATION,
    EMPTY_INPUT,
    TOO_MANY_FILES,
    FILE_USED,
    FILE_GONE,
    ORIGINAL_GONE,
    FIELD_LOCKED,
    QUESTION_STALE,
    BAD_QUANTITY,
    /** later changes stand on it */
    HAS_DEPENDENCIES,
    NOT_OWNER,
    /** what we pay is seen and changed only with «Финансы» */
    FINANCE_ONLY,
    READING_RUNNING,
    NOTHING_TO_READ,
    PRODUCT_GONE,
    BAD_FILTER,
    RESTORE_EXPIRED,
    DUPLICATE_INPUT,
    REASON_REQUIRED,
    /** nothing is remembered by these words any more */
    ALREADY_REVOKED,
    DUPLICATE_SUPPLIER,
    SUPPLIER_CHANGED,
    /** the new card is no longer among the cards of the supply */
    CARD_GONE,
    /** everything ordered has come */
    NO_EXPECTED_LINES,
    /** the box is received or given up */
    BOX_CLOSED,
    /** some goods have no number, or must be counted once more; {@code goods} — which */
    COUNT_INCOMPLETE,
    /** nothing was found in the box */
    EMPTY_BOX,
    /** the shop is not what the person saw; {@code preview} — the new calculation */
    PREVIEW_CHANGED,
    /** the retail price of {@code goods} is not agreed to */
    PRICE_CONFIRMATION_REQUIRED,
    PRICE_CHANGED,
    /** the number or the purchase of the goods is not the one the price was agreed for */
    PRICE_BASIS_CHANGED,
    /** variants of one card have one price */
    PRODUCT_PRICE_CONFLICT,
    /** the batch was received by the previous version of the shop */
    RECEIVED_BEFORE,
    /** what the thing cost or which ordered goods it replaces is not said */
    SOURCE_MISSING,
    /** nothing is left to decide about, or the decision was taken back */
    ALREADY_RESOLVED,
    /** some of the units were sold, written off or moved since */
    UNITS_USED,
    /** the units are kept for people in the queue */
    HOLD_CONFLICT,
    /** the days do not make a term */
    BAD_ETA,
    /** a box is being counted */
    BOX_OPEN,
    /** what to do with the people waiting is not said; {@code choices} — what is possible */
    QUEUE_CHOICE_REQUIRED,
    /** another supply has this order number now; {@code supply} — which */
    DUPLICATE_ORDER,
    /** the parts do not make up the line */
    TOTAL_CHANGED,
    /** some of it has come already, or will not come at all */
    ALREADY_RECEIVED,
    /** pictures and the orders on them go to another supply only together */
    WHOLE_ORDER,
    /** nothing would be left here: the supplies are to be merged */
    NOTHING_LEFT,
    /** the two supplies say different things; {@code what} — about what */
    MERGE_CONFLICT,
    /** the AI is still preparing the new cards */
    CARDS_BUSY,
    /** the line is divided: its number and price belong to the whole of it */
    LINE_SPLIT,
    /** the card has no price, category, photo or characteristics to be shown with; {@code cards} — what is missing */
    CARD_INCOMPLETE,
    /** the card is not what the action is for; {@code cards} — why */
    CATALOG_CHANGED,
    /** there is nothing to promise yet; {@code refused} — why */
    PREORDER_NOT_ALLOWED,
    EXPENSE_GONE,
    /** the same sum for the same thing is there already */
    DUPLICATE_EXPENSE,
    /** the shares typed by hand do not make up the expense */
    UNALLOCATED,
    /** goods would cost less than nothing */
    COST_BELOW_ZERO,
    /** {@code gaps} — what is not known or not done yet */
    COSTS_NOT_READY,
    /** the costs are closed on the strength of this document */
    FILE_LOCKED,
    /** fewer are on the shelf than are to be taken off it; {@code left} — how many */
    NEGATIVE_STOCK,
    /** some of these units are sold or written off already; {@code left} — how many are not */
    SALE_PROOF_REQUIRED,
    /** none of it has come: it is received with a box */
    NOT_RECEIVED,
    /** The old stock is not what its author saw any more. */
    LOT_CHANGED,
    /** the check was never begun anew, or the order has been fixed or regrouped since */
    NO_FORMER_CHECK;

    @Override
    public String code() {
        return name();
    }
}
