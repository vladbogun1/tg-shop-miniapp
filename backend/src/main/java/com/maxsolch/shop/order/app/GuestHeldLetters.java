package com.maxsolch.shop.order.app;

import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderMessage;
import com.maxsolch.shop.order.domain.SenderType;
import com.maxsolch.shop.order.infra.GuestLetterProperties;
import com.maxsolch.shop.order.infra.OrderMessageRepository;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Letters to a guest that wait a little in the queue because something may join them: several answers in the chat make
 * one letter (none, when the guest reads them on the page first), and «payment received» travels with the receipt.
 * Telegram has no daily limit, the bot says everything at once.
 *
 * <p>What a held letter is about is in its key. A letter is replaced, never edited: the mail job may have read the old
 * text already, and then {@link Mailer#drop} says no and the news gets a letter of its own.
 */
@Component
public class GuestHeldLetters {

    private static final String PAYMENT_RECEIVED = "PAYMENT_RECEIVED";
    /** Longer than the mail servers may think about a letter with a receipt. */
    private static final Duration SENDING = Duration.ofMinutes(10);

    private final GuestMail mail;
    private final Mailer mailer;
    private final OrderMessageRepository chat;
    private final Messages messages;
    private final GuestLetterProperties props;
    private final Clock clock;

    GuestHeldLetters(GuestMail mail, Mailer mailer, OrderMessageRepository chat, Messages messages,
                     GuestLetterProperties props, Clock clock) {
        this.mail = mail;
        this.mailer = mailer;
        this.chat = chat;
        this.messages = messages;
        this.props = props;
        this.clock = clock;
    }

    /** @return false when the event is not of the kind that waits */
    boolean take(Order order, OrderEvents.ForCustomer event) {
        if (event instanceof OrderEvents.PaymentReceived e) {
            String key = e.invoiceExtId() == null ? UUID.randomUUID().toString() : paymentKey(e.invoiceExtId());
            mail.queue(order.getId(), PAYMENT_RECEIVED, key, clock.instant().plus(props.getPaymentHold()),
                    locale -> OrderNotes.paid(messages, locale, order, e.amountMinor()));
            return true;
        }
        if (event instanceof OrderEvents.ChatMessagePosted e && e.fromAdmin()) {
            answered(order);
            return true;
        }
        return false;
    }

    private void answered(Order order) {
        byte[] id = order.getId();
        long last = chat.findFirstByOrderIdAndSenderTypeOrderByIdDesc(id, SenderType.ADMIN).orElseThrow().getId();
        long first = takeBack(id).orElse(last);
        queue(order, chat.findByOrderIdAndSenderTypeAndIdBetweenOrderById(id, SenderType.ADMIN, first, last));
    }

    /** The answers whose letter still waits; the letter is no more, so the caller passes them on some other way. */
    List<OrderMessage> takeAnswers(byte[] orderId) {
        return takeBack(orderId).map(first -> chat.findByOrderIdAndSenderTypeAndIdBetweenOrderById(
                orderId, SenderType.ADMIN, first, Long.MAX_VALUE)).orElse(List.of());
    }

    /** One letter with these answers, to the guest's present address. */
    void queue(Order order, List<OrderMessage> answers) {
        if (answers.isEmpty()) {
            return;
        }
        byte[] id = order.getId();
        Instant pause = clock.instant().plus(props.getChatPause());
        Instant limit = answers.getFirst().getCreatedAt().plus(props.getChatLimit());
        mail.queue(id, GuestMail.CHAT_REPLY, "chat:" + UuidUtil.toString(id) + ":" + answers.getFirst().getId() + ":" + answers.getLast().getId(),
                pause.isBefore(limit) ? pause : limit,
                locale -> OrderNotes.chat(messages, locale, order, answers.stream().map(MessageService::previewOf).toList()));
    }

    /** Drops the waiting letter with answers; the id of the first of them. */
    private Optional<Long> takeBack(byte[] orderId) {
        return mailer.waiting(orderId, GuestMail.CHAT_REPLY).filter(mailer::drop).map(key -> Long.parseLong(key.split(":")[2]));
    }

    /** The guest has seen the chat on the order's page: no letter about it. After the messages are marked read. */
    public void chatRead(byte[] orderId) {
        // The key first: an answer posted from here on changes it, and its letter stays.
        mailer.waiting(orderId, GuestMail.CHAT_REPLY).ifPresent(key -> {
            if (chat.countByOrderIdAndSenderTypeAndReadAtIsNull(orderId, SenderType.ADMIN) == 0) {
                mailer.drop(key);
            }
        });
    }

    /** The receipt of a payment, and which payment that was; {@code sale} = not of a refund. */
    public record Receipt(String invoiceExtId, long amountMinor, boolean sale, String caption, String fileName, byte[] pdf) {
    }

    /**
     * Sends a receipt at once, with «payment received» in the same letter when that one has not gone out. If the
     * receipt cannot be sent, «payment received» goes alone and waits no more. Not inside a transaction.
     */
    public Mailer.Sent sendReceipt(Order order, Receipt r) {
        String payment = paymentKey(r.invoiceExtId());
        boolean joined = r.sale() && mailer.hold(payment, clock.instant().plus(SENDING));
        if (!joined) {
            return mail.sendReceipt(order, r.caption(), r.fileName(), r.pdf());
        }
        boolean sent = false;
        try {
            String paid = OrderNotes.paid(messages, GuestMail.localeOf(order), order, r.amountMinor());
            Mailer.Sent result = mail.sendReceipt(order, paid + "\n\n" + r.caption(), r.fileName(), r.pdf());
            sent = result.ok();
            return result;
        } finally {
            if (sent) {
                mailer.drop(payment);
            } else {
                mailer.hold(payment, clock.instant());
            }
        }
    }

    private static String paymentKey(String invoiceExtId) {
        return "paid:" + invoiceExtId;
    }
}
