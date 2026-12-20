package com.maxsolch.shop.order.domain;

/**
 * Channel an order was placed through ({@code orders.source}, VARCHAR since V78).
 *
 * <p>{@link #ROZETKA}: an order taken from the shop's Rozetka store by the marketplace module. Nothing writes it
 * yet: this release only teaches every reader the value, so that a later rollback to it can still load such rows.
 * Never roll back below the first release that knows a source already stored in the database.
 */
public enum OrderSource {
    MINIAPP,
    WEB,
    ADMIN,
    ROZETKA
}
