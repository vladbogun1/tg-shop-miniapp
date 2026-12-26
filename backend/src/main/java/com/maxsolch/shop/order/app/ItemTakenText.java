package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.platform.i18n.Messages;

import java.util.Locale;

import static com.maxsolch.shop.platform.util.Texts.escHtml;

/** «Замість «A» покладемо «B»»: the lines of the bot message about goods that left the order. */
final class ItemTakenText {

    private ItemTakenText() {
    }

    static String of(Messages messages, Locale locale, OrderEvents.Edited event) {
        OrderEvents.Taken taken = event.taken();
        String old = goods(taken.title(), taken.variantName(), taken.quantity());
        String text = event.kind() == OrderEvents.EditKind.REPLACED
                ? messages.get(locale, "bot.changed.replaced", old,
                        goods(event.productTitle(), event.variantName(), event.quantity()))
                : messages.get(locale, "bot.changed.removed", old);
        return taken.reason() == null || !taken.reason().forCustomer() ? text
                : text + "\n" + messages.get(locale, "bot.changed.reason." + taken.reason().name());
    }

    private static String goods(String title, String variantName, int quantity) {
        return escHtml(title) + (variantName == null || variantName.isBlank() ? "" : " (" + escHtml(variantName) + ")")
                + (quantity > 1 ? " × " + quantity : "");
    }
}
