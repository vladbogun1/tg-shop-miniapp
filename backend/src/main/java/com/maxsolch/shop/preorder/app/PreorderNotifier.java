package com.maxsolch.shop.preorder.app;

import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.preorder.domain.PreorderNotice;
import com.maxsolch.shop.preorder.domain.PreorderSubscription.Status;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.translation.app.BotTexts;
import com.maxsolch.shop.procurement.app.BatchDtos.EtaDto;
import com.maxsolch.shop.preorder.app.PreorderDtos.MyPreorderDto;
import com.maxsolch.shop.notification.app.CustomerBot;
import com.maxsolch.shop.notification.app.NoticeWriter;
import com.maxsolch.shop.notification.domain.Notice;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.maxsolch.shop.platform.util.Texts.escHtml;

/**
 * The words of the pre-order queue's bot messages ({@link PreorderNotices} decides who is told what, the outbox
 * delivers). They are written when the message goes out, from the place as it is then. Texts are {@code bot.preorder.*} in the customer's
 * language (i18n/messages_*.properties, like the other bot phrases).
 */
@Component
public class PreorderNotifier implements NoticeWriter {

    private static final DateTimeFormatter HOLD = DateTimeFormatter.ofPattern("HH:mm, dd.MM");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM");

    private final PreorderQueueReader queue;
    private final CustomerBot customer;
    private final BotTexts texts;
    private final ObjectMapper json;
    private final Clock clock;
    private final java.time.ZoneId zone;

    public PreorderNotifier(PreorderQueueReader queue, CustomerBot customer, BotTexts texts, ObjectMapper json,
                            Clock clock, ShopZone shopZone) {
        this.queue = queue;
        this.customer = customer;
        this.texts = texts;
        this.json = json;
        this.clock = clock;
        this.zone = shopZone.zone();
    }

    @Override
    public boolean writes(String kind) {
        return PreorderNotice.Kind.known(kind);
    }

    @Override
    public CustomerBot.Dm write(Notice notice, Locale locale) {
        PreorderNotice said = facts(notice);
        PreorderNotice.Kind kind = PreorderNotice.Kind.of(notice.kind());
        return queue.describe(said.place(), locale)
                .filter(d -> stillTrue(kind, said, d.place()))
                .map(d -> text(kind, said, d, locale))
                .orElse(null);
    }

    /** The place may have changed since: a unit bought, a hold over or taken back is not announced any more. */
    private boolean stillTrue(PreorderNotice.Kind kind, PreorderNotice said, MyPreorderDto now) {
        Status status = Status.valueOf(now.status());
        return switch (kind) {
            case SUBSCRIBED -> status.live();
            case HOLD, HOLD_ENDING -> status == Status.HELD && sameHold(said.holdUntil(), now.holdUntil());
            case ARRIVED -> status == Status.NOTIFIED && sameHold(said.holdUntil(), now.holdUntil());
            case STILL_WAITING, BATCH_CANCELLED -> status == Status.WAITING;
            case HOLD_EXPIRED -> status == Status.EXPIRED;
            case CLOSED -> status == Status.CANCELLED;
        };
    }

    /** The database rounds the moment, so equality is within a second. */
    private boolean sameHold(Instant said, Instant now) {
        if (said == null || now == null) {
            return said == now;
        }
        return Duration.between(said, now).abs().compareTo(Duration.ofSeconds(1)) < 0 && now.isAfter(clock.instant());
    }

    private CustomerBot.Dm text(PreorderNotice.Kind kind, PreorderNotice said, PreorderQueueReader.Described d, Locale l) {
        MyPreorderDto p = d.place();
        return switch (kind) {
            case SUBSCRIBED -> new CustomerBot.Dm(subscribed(p, l), mineButton(l));
            case HOLD -> new CustomerBot.Dm(held(d, l), buyButton(p, l));
            case ARRIVED -> new CustomerBot.Dm(texts.get(l, "bot.preorder.arrived", title(p)), buyButton(p, l));
            case HOLD_ENDING -> new CustomerBot.Dm(
                    texts.get(l, "bot.preorder.ending", title(p), at(p.holdUntil(), TIME)), buyButton(p, l));
            case HOLD_EXPIRED -> new CustomerBot.Dm(texts.get(l, "bot.preorder.expired", title(p)), mineButton(l));
            case STILL_WAITING -> new CustomerBot.Dm(
                    texts.get(l, "bot.preorder.stillWaiting", title(p), said.position()), mineButton(l));
            case CLOSED -> new CustomerBot.Dm(texts.get(l, closedKey(said.reason()), title(p)), mineButton(l));
            case BATCH_CANCELLED -> new CustomerBot.Dm(
                    texts.get(l, "bot.preorder.batchCancelledKept", title(p)), mineButton(l));
        };
    }

    private String subscribed(MyPreorderDto p, Locale l) {
        return p.eta() == null
                ? texts.get(l, "bot.preorder.subscribedNotify", title(p))
                : texts.get(l, "bot.preorder.subscribed", title(p), p.position() == null ? 1 : p.position(),
                        p.qty(), eta(p.eta(), l));
    }

    private String held(PreorderQueueReader.Described d, Locale l) {
        MyPreorderDto p = d.place();
        String text = texts.get(l, "bot.preorder.held", title(p), p.heldQty(), at(p.holdUntil(), HOLD),
                MoneyFormat.amount(d.priceMinor()));
        return p.heldQty() < p.qty() ? text + texts.get(l, "bot.preorder.heldPartial", p.qty() - p.heldQty()) : text;
    }

    private static String closedKey(String reason) {
        return switch (reason == null ? "" : reason) {
            case "BATCH_CANCELLED" -> "bot.preorder.batchCancelled";
            case "PRODUCT_GONE" -> "bot.preorder.productGone";
            default -> "bot.preorder.removed";
        };
    }

    // ----- helpers -----

    private PreorderNotice facts(Notice notice) {
        try {
            return json.readValue(notice.payload(), PreorderNotice.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("outbox message " + notice.id(), e);
        }
    }

    private static String title(MyPreorderDto p) {
        String t = p.productTitle() == null ? "" : p.productTitle();
        if (p.variantName() != null && !p.variantName().isBlank()) {
            t += " (" + p.variantName() + ")";
        }
        return "<b>" + escHtml(t) + "</b>";
    }

    /** «Очікуємо: 10.11 – 20.11\n», or empty when the shop keeps the date to itself. */
    private String eta(EtaDto eta, Locale l) {
        if (eta == null || "HIDDEN".equals(eta.mode())) {
            return "";
        }
        String when = switch (eta.mode()) {
            case "DATE" -> eta.from() == null ? null : day(eta.from());
            case "RANGE" -> eta.from() == null || eta.to() == null ? null : day(eta.from()) + " – " + day(eta.to());
            case "APPROX" -> eta.approxWeeks() == null || eta.approxWeeks() <= 0
                    ? texts.get(l, "bot.preorder.soon")
                    : texts.get(l, "bot.preorder.approxWeeks", eta.approxWeeks());
            default -> null;
        };
        return when == null ? "" : texts.get(l, "bot.preorder.eta", when);
    }

    private static String day(LocalDate d) {
        return d.format(DAY);
    }

    private String at(Instant t, DateTimeFormatter f) {
        return t == null ? "" : t.atZone(zone).format(f);
    }

    private InlineKeyboardMarkup buyButton(MyPreorderDto p, Locale l) {
        return button(l, "bot.preorder.btnBuy", "pp_" + p.productId());
    }

    private InlineKeyboardMarkup mineButton(Locale l) {
        return button(l, "bot.preorder.btnMine", "preorders");
    }

    private InlineKeyboardMarkup button(Locale l, String label, String startApp) {
        return customer.miniAppButton(texts.get(l, label), startApp);
    }
}
