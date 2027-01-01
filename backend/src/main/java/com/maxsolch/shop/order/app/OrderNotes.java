package com.maxsolch.shop.order.app;

import com.maxsolch.shop.notification.app.ChatQuote;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.platform.i18n.ChatPreview;
import com.maxsolch.shop.platform.i18n.Messages;

import java.util.List;
import java.util.Locale;

import static com.maxsolch.shop.notification.app.TgFormat.money;
import static com.maxsolch.shop.notification.app.TgFormat.nz;
import static com.maxsolch.shop.order.app.OrderTg.shortId;

/** The texts that both the bot and a guest's letters are made of. */
final class OrderNotes {

    private OrderNotes() {
    }

    /** The shop's answers in the chat, oldest first; each is its text or the placeholder of a photo/file. */
    static String chat(Messages messages, Locale locale, Order order, List<String> answers) {
        StringBuilder text = new StringBuilder(messages.get(locale, "bot.newMessage", shortId(order))).append('\n');
        answers.forEach(a -> text.append(ChatQuote.html(ChatPreview.localize(a, locale, messages))));
        return text.append(messages.get(locale, "bot.newMessage.cta")).toString();
    }

    /** Money arrived online. */
    static String paid(Messages messages, Locale locale, Order order, long amountMinor) {
        String cur = " " + nz(order.getCurrency());
        // Not the first money of the order: there is nothing left to check and confirm.
        boolean again = order.getReceivedMinor() > amountMinor && OrderMoney.amountDueMinor(order) == 0;
        // A guest has only the letter to learn from what is left to pay after a prepayment; an extra part payment
        // must not read as «paid in full» either.
        long rest = (order.isGuest() || again) && OrderMoney.amountDueMinor(order) == 0 ? OrderMoney.codMinor(order) : 0;
        return messages.get(locale, "bot.paid.title") + "\n"
                + messages.get(locale, "bot.order") + " <b>#" + shortId(order) + "</b>\n"
                + messages.get(locale, paidKey(order, again, rest), money(amountMinor) + cur)
                + (rest > 0 ? "\n" + messages.get(locale, "bot.paid.rest", money(rest) + cur) : "");
    }

    /** A guest's letter may come after «the order is confirmed»: it does not promise to check and confirm. */
    private static String paidKey(Order order, boolean again, long rest) {
        return again && rest == 0 ? "bot.paid.topUp" : order.isGuest() || again ? "mail.guest.paid" : "bot.paid.body";
    }
}
