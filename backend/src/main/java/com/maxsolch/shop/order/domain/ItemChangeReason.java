package com.maxsolch.shop.order.domain;

/** Why an admin replaced or removed a line; optional. */
public enum ItemChangeReason {
    OUT_OF_STOCK("нет в наличии"),
    CUSTOMER_ASKED("попросил покупатель"),
    MISTAKE("ошибка в заказе");

    private final String label;

    ItemChangeReason(String label) {
        this.label = label;
    }

    /** Russian, for the admin journal. */
    public String label() {
        return label;
    }

    /** «Ошибка в заказе» is the shop's own business, the customer is not told. */
    public boolean forCustomer() {
        return this != MISTAKE;
    }
}
