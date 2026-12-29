package com.maxsolch.shop.procurement.domain;

/** Why the cost of a supply is not final yet. */
public enum SupplyCostGap {
    GOODS_COMING,
    /** a box is being counted */
    BOX_OPEN,
    /** things of a box nobody has decided about */
    THINGS_ASIDE,
    FREIGHT_UNKNOWN,
    FREIGHT_WAITING,
    /** the delivery is billed, the bill is not entered */
    BILL_MISSING,
    /** the delivery is said to cost nothing, and there is a bill */
    BILL_UNEXPECTED,
    NO_RATE,
    NO_PRICE,
    /** the goods an expense was paid for are not here */
    NOT_SPREAD
}
