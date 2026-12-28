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
    CARD_GONE;

    @Override
    public String code() {
        return name();
    }
}
