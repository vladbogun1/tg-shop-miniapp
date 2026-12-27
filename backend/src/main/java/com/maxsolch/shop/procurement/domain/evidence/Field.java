package com.maxsolch.shop.procurement.domain.evidence;

/** What can be asked, answered and proved about a supply. */
public enum Field {
    /** the document */
    SELLER, ORDER_NO, ORDERED_ON, CURRENCY, TOTAL,
    /** one money row of the document: what a discount or a fee belongs to */
    AMOUNT, BELONGS,
    /** a place nobody read; two pictures that may repeat each other */
    HOLE, REPEAT,
    /** the supply */
    FREIGHT,
    /** a line: is it goods at all, what is written, how much */
    STATE, NAME, MODEL, COLOR, MARKING, QTY, UNIT,
    /** the product of the shop: an execution or NEW; why it is right although the texts disagree */
    PRODUCT, PRODUCT_REASON,
    /** why the price is unusual or zero */
    PRICE_REASON, FREE_REASON
}
