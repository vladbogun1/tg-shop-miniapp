package com.maxsolch.shop.order.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.i18n.AppLocale;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;

import static com.maxsolch.shop.platform.util.Texts.escHtml;

/**
 * Letters to a customer who ordered without signing in: the same words the bot would say, with one button that opens
 * the order by its personal link. The transport (queue, repeats, layout) is the mail module's.
 */
@Component
public class GuestMail {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_SUBJECT = 120;

    private final OrderRepository orders;
    private final OrderGuestRepository guests;
    private final GuestLinks links;
    private final Mailer mailer;
    private final Messages messages;
    private final ShopZone shopZone;
    private final ActivityLog activity;

    GuestMail(OrderRepository orders, OrderGuestRepository guests, GuestLinks links, Mailer mailer, Messages messages,
              ShopZone shopZone, ActivityLog activity) {
        this.orders = orders;
        this.guests = guests;
        this.links = links;
        this.mailer = mailer;
        this.messages = messages;
        this.shopZone = shopZone;
        this.activity = activity;
    }

    public boolean enabled() {
        return mailer.enabled();
    }

    /** Mail is set up and the order was placed by a guest. */
    boolean canReach(byte[] orderId) {
        return mailer.enabled() && guests.existsById(orderId);
    }

    public static Locale localeOf(Order order) {
        return AppLocale.parseOrDefault(order.getGuestLocale()).javaLocale();
    }

    /**
     * Puts a message about the order into the mail queue. Each call is one event, so each has its own key.
     *
     * @return whether the letter is in the queue
     */
    boolean queue(byte[] orderId, String type, Function<Locale, CustomerNote> compose) {
        OrderGuest guest = mailer.enabled() ? guests.findById(orderId).orElse(null) : null;
        Order order = guest == null ? null : orders.findById(orderId).orElse(null);
        if (order == null) {
            return false;
        }
        CustomerNote note = compose.apply(localeOf(order));
        return note != null && mailer.queue(UUID.randomUUID().toString(), type, order.getId(), guest.getEmail(),
                content(order, guest, note.text(), button(note)));
    }

    /** «We have your order»: the goods, what to pay and until when, the link. In the transaction of the order. */
    void queueConfirmation(Order order, OrderGuest guest) {
        Locale locale = localeOf(order);
        StringBuilder t = new StringBuilder(messages.get(locale, "mail.guest.placed", shortId(order))).append("\n\n");
        for (OrderItem i : order.getItems()) {
            t.append("• ").append(escHtml(i.getTitleSnapshot()));
            if (i.getVariantNameSnapshot() != null) {
                t.append(" (").append(escHtml(i.getVariantNameSnapshot())).append(")");
            }
            t.append(" × ").append(i.getQuantity()).append('\n');
        }
        t.append(messages.get(locale, "mail.guest.total", MoneyFormat.uah(order.getTotalMinor()))).append("\n\n");
        if (!order.isPaid() && order.getPaymentDueAt() != null) {
            t.append(messages.get(locale, "mail.guest.payUntil",
                    order.getPaymentDueAt().atZone(shopZone.zone()).format(TIME))).append('\n');
        }
        t.append(messages.get(locale, "mail.guest.howToOpen"));
        mailer.queue(UUID.randomUUID().toString(), "ORDER_LINK", order.getId(), guest.getEmail(),
                content(order, guest, t.toString(), null));
    }

    /** A payment receipt with the PDF, sent at once: the receipt job repeats by itself. Not inside a transaction. */
    public Mailer.Sent sendReceipt(Order order, String html, String fileName, byte[] pdf) {
        OrderGuest guest = guests.findById(order.getId()).orElse(null);
        if (guest == null) {
            return new Mailer.Sent(false, true, "no address");
        }
        Mailer.Sent sent = mailer.sendNow(guest.getEmail(), content(order, guest, html, null),
                new Letter.Attachment(fileName, "application/pdf", pdf));
        ActivityLog.Entry line = ActivityLog.Entry.of(ActivityLog.MAIL, "RECEIPT").order(order.getId())
                .text(html).detail("to", Letter.mask(guest.getEmail())).detail("file", fileName);
        activity.record(sent.ok() ? line : line.failed("MAIL_ERROR", sent.error()));
        return sent;
    }

    private LetterLayout.Content content(Order order, OrderGuest guest, String html, CustomerNote.Button button) {
        Locale locale = localeOf(order);
        String label = button == null ? messages.get(locale, "bot.openOrder") : button.label();
        String url = links.url(order, guest);
        if (button != null && button.url() != null) {
            url = button.url();
        } else if (button != null && button.startApp().startsWith("order_")) {
            url = links.chatUrl(order, guest);
        }
        return new LetterLayout.Content(locale.getLanguage(), links.site(), subject(order, html, locale), html, label,
                url, messages.get(locale, "mail.guest.footer"));
    }

    private static CustomerNote.Button button(CustomerNote note) {
        // The order's page has everything the other buttons lead to; an outside link stays in the text of the page.
        return note.buttons().stream().filter(b -> b.url() == null).findFirst().orElse(null);
    }

    /** The first line of the message without the markup and the emoji, and the order's number when it is not there. */
    private String subject(Order order, String html, Locale locale) {
        String line = html.split("\n", 2)[0].replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replaceFirst("^[^\\p{L}\\p{N}]+", "").trim();
        String id = shortId(order);
        String full = line.contains(id) ? line : line + " · " + messages.get(locale, "bot.order") + " #" + id;
        return full.length() <= MAX_SUBJECT ? full : full.substring(0, MAX_SUBJECT - 1) + "…";
    }

    private static String shortId(Order order) {
        return UuidUtil.toString(order.getId()).substring(0, 8);
    }
}
