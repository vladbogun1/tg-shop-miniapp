package com.maxsolch.shop.order.app;

import java.util.List;

/**
 * One message about an order to its customer, whatever carries it: the simple HTML text (b, i, code, a, blockquote,
 * line breaks as {@code \n}) and what the customer may press under it.
 */
public record CustomerNote(String text, List<Button> buttons) {

    public CustomerNote(String text, Button button) {
        this(text, List.of(button));
    }

    /**
     * Opens a page of the shop ({@code startApp}: {@code view_<id>}, {@code order_<id>}, {@code cart}) or, when
     * {@code url} is set, an outside address.
     */
    public record Button(String label, String startApp, String url) {

        static Button shop(String label, String startApp) {
            return new Button(label, startApp, null);
        }

        public static Button link(String label, String url) {
            return new Button(label, null, url);
        }

        /** The order's chat. */
        public static Button chat(String label, String orderId) {
            return shop(label, "order_" + orderId);
        }
    }
}
