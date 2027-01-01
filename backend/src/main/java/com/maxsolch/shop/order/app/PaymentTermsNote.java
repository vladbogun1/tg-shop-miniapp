package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.time.ShopZone;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.maxsolch.shop.notification.app.TgFormat.money;
import static com.maxsolch.shop.notification.app.TgFormat.nz;
import static com.maxsolch.shop.order.app.OrderTg.idStr;
import static com.maxsolch.shop.order.app.OrderTg.shortId;

/** The message after «Изменить оплату»: what has arrived, what to pay online, what on delivery. */
final class PaymentTermsNote {

    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private PaymentTermsNote() {
    }

    static CustomerNote of(Messages messages, Locale locale, Order order, ShopZone zone) {
        String cur = " " + nz(order.getCurrency());
        long received = OrderMoney.receivedMinor(order);
        long due = OrderMoney.amountDueMinor(order);
        long rest = OrderMoney.codMinor(order) - due;
        StringBuilder t = new StringBuilder(messages.get(locale, "bot.paymentTerms.title")).append('\n')
                .append(messages.get(locale, "bot.order")).append(" <b>#").append(shortId(order)).append("</b>");
        if (received > 0) {
            t.append('\n').append(messages.get(locale, "bot.paymentTerms.received", money(received) + cur));
        }
        if (due > 0) {
            t.append('\n').append(messages.get(locale, order.isPaid() && order.isBalanceOnDelivery()
                    ? "bot.paymentTerms.optional" : "bot.paymentTerms.online", money(due) + cur));
        }
        if (rest > 0) {
            t.append('\n').append(messages.get(locale, "bot.paymentTerms.rest", money(rest) + cur));
        }
        if (cancelledWhenLate(order)) {
            t.append('\n').append(messages.get(locale, "bot.paymentTerms.until",
                    order.getPaymentDueAt().atZone(zone.zone()).format(UNTIL)));
        }
        return new CustomerNote(t.toString(), CustomerNote.Button.shop(due > 0
                ? messages.get(locale, "bot.topUp.button", money(due) + cur)
                : messages.get(locale, "bot.openOrder"), "view_" + idStr(order)));
    }

    /** Only a new order with no money at all is cancelled by the clock. */
    private static boolean cancelledWhenLate(Order order) {
        return order.getStatus() == OrderStatus.NEW && !order.isPaid() && order.getReceivedMinor() <= 0
                && order.getPaymentDueAt() != null;
    }
}
