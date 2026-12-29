package com.maxsolch.shop.order.app;

/**
 * An order placed without signing in that the customer may move to the account.
 *
 * @param canAdd false = it is not paid yet: until then it belongs to whoever holds the letter
 */
public record GuestOrderToAdd(OrderSummaryDto order, boolean canAdd) {
}
