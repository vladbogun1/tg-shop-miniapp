package com.maxsolch.shop.order.app;

import com.maxsolch.shop.catalog.app.CatalogNames;
import com.maxsolch.shop.translation.domain.ContentLocale;
import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.domain.PaymentPostponement;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.i18n.AppLocale;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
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
    /** A postponed deadline is days away: the time alone would read as today. */
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd.MM HH:mm");
    private static final int MAX_SUBJECT = 120;
    static final String CHAT_REPLY = "CHAT_REPLY";

    private final OrderRepository orders;
    private final OrderGuestRepository guests;
    private final GuestLinks links;
    private final Mailer mailer;
    private final Messages messages;
    private final ShopZone shopZone;
    private final ActivityLog activity;
    private final CatalogNames catalogNames;

    GuestMail(OrderRepository orders, OrderGuestRepository guests, GuestLinks links, Mailer mailer, Messages messages,
              ShopZone shopZone, ActivityLog activity, CatalogNames catalogNames) {
        this.orders = orders;
        this.guests = guests;
        this.links = links;
        this.mailer = mailer;
        this.messages = messages;
        this.shopZone = shopZone;
        this.activity = activity;
        this.catalogNames = catalogNames;
    }

    public boolean enabled() {
        return mailer.enabled();
    }

    /** Mail is set up and the order is a guest's (one moved to an account hears from the bot). */
    boolean canReach(byte[] orderId) {
        return mailer.enabled() && guests.existsById(orderId)
                && orders.findById(orderId).filter(Order::isGuest).isPresent();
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
        return queue(orderId, type, UUID.randomUUID().toString(), null, locale -> {
            CustomerNote note = compose.apply(locale);
            return note == null ? null : note.text();
        });
    }

    /** As {@link Mailer#queue}: the letter has a key and waits until {@code sendAt} (see {@link GuestHeldLetters}). */
    boolean queue(byte[] orderId, String type, String key, Instant sendAt, Function<Locale, String> compose) {
        OrderGuest guest = mailer.enabled() ? guests.findById(orderId).orElse(null) : null;
        Order order = guest == null ? null : orders.findById(orderId).filter(Order::isGuest).orElse(null);
        if (order == null) {
            return false;
        }
        String text = compose.apply(localeOf(order));
        return text != null && mailer.queue(key, type, order.getId(), guest.getEmail(),
                content(order, guest, text, CHAT_REPLY.equals(type)), sendAt);
    }

    /** «We have your order»: the goods, what to pay and until when, the link. In the transaction of the order. */
    void queueConfirmation(Order order, OrderGuest guest) {
        Locale locale = localeOf(order);
        StringBuilder t = new StringBuilder(messages.get(locale, "mail.guest.placed", shortId(order))).append("\n\n");
        appendGoods(t, order, locale.getLanguage());
        t.append(messages.get(locale, "mail.guest.total", MoneyFormat.uah(order.getTotalMinor()))).append('\n');
        long now = OrderMoney.amountDueMinor(order);
        long onDelivery = OrderMoney.codMinor(order) - now;
        if (now > 0 && onDelivery > 0) {
            t.append(messages.get(locale, "mail.guest.prepay", MoneyFormat.uah(now), MoneyFormat.uah(onDelivery))).append('\n');
        } else if (onDelivery > 0 && (order.getStatus() == OrderStatus.NEW || order.getStatus() == OrderStatus.APPROVED)) {
            // The link sent again after the prepayment.
            t.append(messages.get(locale, "bot.paid.rest", MoneyFormat.uah(onDelivery))).append('\n');
        }
        t.append('\n');
        if (order.getStatus() == OrderStatus.NEW && !order.isPaid() && order.getPaymentDueAt() != null) {
            t.append(messages.get(locale, "mail.guest.payUntil",
                    order.getPaymentDueAt().atZone(shopZone.zone())
                            .format(PaymentPostponement.active(order) ? DAY_TIME : TIME))).append('\n');
        }
        t.append(messages.get(locale, "mail.guest.howToOpen"));
        mailer.queue(UUID.randomUUID().toString(), "ORDER_LINK", order.getId(), guest.getEmail(),
                content(order, guest, t.toString(), false));
    }

    /** Names in the customer's language, as on the order's page: the snapshots are Russian. */
    private void appendGoods(StringBuilder t, Order order, String lang) {
        CatalogNames.ItemNames names = ContentLocale.isTranslated(lang) ? catalogNames.orderItemNames(
                order.getItems().stream().map(OrderItem::getProductId).filter(Objects::nonNull).toList(),
                order.getItems().stream().map(OrderItem::getVariantId).filter(Objects::nonNull).toList(), lang)
                : CatalogNames.ItemNames.EMPTY;
        for (OrderItem i : order.getItems()) {
            String variant = names.variant(idOf(i.getVariantId()), i.getVariantNameSnapshot());
            t.append("• ").append(escHtml(names.title(idOf(i.getProductId()), i.getTitleSnapshot())))
                    .append(variant == null ? "" : " (" + escHtml(variant) + ")")
                    .append(" × ").append(i.getQuantity()).append('\n');
        }
    }

    private static String idOf(byte[] id) {
        return id == null ? null : UuidUtil.toString(id);
    }

    /** A payment receipt with the PDF, sent at once: the receipt job repeats by itself. Not inside a transaction. */
    Mailer.Sent sendReceipt(Order order, String html, String fileName, byte[] pdf) {
        OrderGuest guest = guests.findById(order.getId()).orElse(null);
        if (guest == null) {
            return new Mailer.Sent(false, true, "no address");
        }
        Mailer.Sent sent = mailer.sendNow(guest.getEmail(), content(order, guest, html, false),
                new Letter.Attachment(fileName, "application/pdf", pdf));
        ActivityLog.Entry line = ActivityLog.Entry.of(ActivityLog.MAIL, "RECEIPT").order(order.getId())
                .text(html).detail("to", Letter.mask(guest.getEmail())).detail("file", fileName);
        activity.record(sent.ok() ? line : line.failed("MAIL_ERROR", sent.error()));
        return sent;
    }

    /**
     * One button, always to the order: its page has everything the bot's buttons lead to (the cart, a product and the
     * review need the bot), and only an answer in the chat opens it at the chat.
     */
    private LetterLayout.Content content(Order order, OrderGuest guest, String html, boolean chat) {
        Locale locale = localeOf(order);
        return new LetterLayout.Content(locale.getLanguage(), links.site(), subject(order, html, locale), html,
                messages.get(locale, chat ? "bot.openChat" : "bot.openOrder"),
                chat ? links.chatUrl(order, guest) : links.url(order, guest),
                messages.get(locale, "mail.guest.footer"));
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
