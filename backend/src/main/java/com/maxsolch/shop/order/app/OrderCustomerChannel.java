package com.maxsolch.shop.order.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.notification.app.CustomerBot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * How the shop reaches the customer of an order. The notifiers decide WHAT is said ({@link CustomerNote}); the way
 * it travels, the customer's language and the journal line are decided here, once for all of them.
 */
@Slf4j
@Component
public class OrderCustomerChannel {

    /** The order a message is about and the Telegram account it belongs to (null = none). */
    public record To(byte[] orderId, Long tgUserId) {

        static To of(Order order) {
            return new To(order.getId(), order.getTgUserId());
        }

        public static To of(ShippingOrder order) {
            return new To(order.id(), order.tgUserId());
        }
    }

    private final CustomerBot bot;
    private final GuestMail mail;

    public OrderCustomerChannel(CustomerBot bot, GuestMail mail) {
        this.bot = bot;
        this.mail = mail;
    }

    /** Telegram; e-mail only for an order that has no Telegram account at all, never both. */
    public boolean canReach(To to) {
        return to.tgUserId() == null ? mail.canReach(to.orderId()) : bot.canReach(to.tgUserId());
    }

    /**
     * Best-effort: a failure is logged and swallowed.
     *
     * @param name start of the log line of a failed send
     * @param type type of the journal line
     * @return whether the message went out (a letter: whether it is in the mail queue)
     */
    public boolean send(String name, String type, To to, Function<Locale, CustomerNote> compose) {
        if (to.tgUserId() == null) {
            return queueLetter(name, type, to, compose);
        }
        return canReach(to) && bot.sendTo(name + " failed for order " + UuidUtil.toString(to.orderId()),
                to.tgUserId(), journal(type, to), locale -> dm(compose.apply(locale)));
    }

    private boolean queueLetter(String name, String type, To to, Function<Locale, CustomerNote> compose) {
        try {
            return mail.queue(to.orderId(), type, compose);
        } catch (ConcurrencyFailureException e) {
            throw e; // see GuestLetterListener
        } catch (RuntimeException e) {
            log.warn("{} letter failed for order {}: {}", name, UuidUtil.toString(to.orderId()), e.toString());
            return false;
        }
    }

    /** Journal line for a message that was NOT sent, and why. */
    public void skipped(String type, To to, String text, String reason) {
        bot.skipped(journal(type, to), text, reason);
    }

    private static ActivityLog.Entry journal(String type, To to) {
        return ActivityLog.Entry.bot(type).toCustomer(to.tgUserId()).order(to.orderId());
    }

    private CustomerBot.Dm dm(CustomerNote note) {
        return note == null ? null : new CustomerBot.Dm(note.text(), markup(note.buttons()));
    }

    /** One button per row; a shop button is left out while there is no public address, no rows = no keyboard. */
    private InlineKeyboardMarkup markup(List<CustomerNote.Button> buttons) {
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (CustomerNote.Button b : buttons) {
            if (b.url() != null) {
                rows.add(List.of(InlineKeyboardButton.builder().text(b.label()).url(b.url()).build()));
                continue;
            }
            InlineKeyboardMarkup app = bot.miniAppButton(b.label(), b.startApp());
            if (app != null) {
                rows.addAll(app.getKeyboard());
            }
        }
        return rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build();
    }
}
