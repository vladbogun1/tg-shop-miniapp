package com.maxsolch.shop.procurement.domain;

/** The tabs of the list. */
public enum SupplyGroup {
    /** Everything that is alive. */
    ALL,
    /** Waits for the admin who looks. */
    WAITING,
    /** Fixed, not all of it is here. */
    ON_THE_WAY,
    RECEIVED,
    /** Cancelled, merged into another one or deleted. */
    OFF
}
