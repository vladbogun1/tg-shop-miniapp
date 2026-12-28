package com.maxsolch.shop.procurement.domain.evidence;

/** What can be asked, answered and proved about a supply. */
public enum Field {
    /** the document */
    SELLER, ORDER_NO, ORDERED_ON, CURRENCY, TOTAL,
    /** who we buy from in the shop's own list; is an order with a number we already have another one */
    SUPPLIER, SAME_ORDER,
    /** one money row of the document: what a discount or a fee belongs to */
    AMOUNT, BELONGS,
    /** pictures uploaded by mistake are left out */
    UPLOAD,
    /** a place nobody read; two pictures that may repeat each other */
    HOLE, REPEAT,
    /** the supply; the scope of a rate is {@link Facts#rate} */
    TITLE, ON_HAND, FREIGHT, FREIGHT_DUE, RATE,
    /** a line: is it goods at all, what is written, how much */
    STATE, NAME, MODEL, COLOR, MARKING, QTY, UNIT,
    /** the line is divided: how many units go to each part, {@link LineParts} */
    SPLIT,
    /** the product of the shop: an execution or NEW; why it is right although the texts disagree */
    PRODUCT, PRODUCT_REASON,
    /** why the price is unusual or zero */
    PRICE_REASON, FREE_REASON,
    /** a line of a new product: which card it goes to (the key of another line or {@link Facts#OWN}) and as which variant */
    CARD, VARIANT,
    /** a card that is not in the shop yet; the scope is {@link Facts#card} */
    CARD_TITLE, CARD_CATEGORY, CARD_BRAND, CARD_PRICE, CARD_TEXT, CARD_SPECS, CARD_PHOTOS;

    /** Tells what we pay: shown and changed only with the finance right. */
    public boolean money() {
        return switch (this) {
            case TOTAL, AMOUNT, BELONGS, UNIT, RATE, PRICE_REASON, FREE_REASON -> true;
            default -> false;
        };
    }
}
