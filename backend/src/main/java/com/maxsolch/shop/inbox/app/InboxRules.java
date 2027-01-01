package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.domain.InboxChatRow;
import com.maxsolch.shop.inbox.domain.InboxOrderRow;
import com.maxsolch.shop.inbox.domain.InboxItemType;
import com.maxsolch.shop.inbox.domain.InboxMark;

import com.maxsolch.shop.analytics.app.MetricsDtos.ReorderRow;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.domain.OrderTransitions;
import com.maxsolch.shop.inbox.app.InboxDtos.Group;
import com.maxsolch.shop.inbox.app.InboxDtos.Inbox;
import com.maxsolch.shop.inbox.app.InboxDtos.Item;
import com.maxsolch.shop.site.app.SiteRevalidator;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure selection logic of the «Внимание» screen: which rows exist, their event version, age and
 * order of urgency, and which of them the owner's marks hide. No I/O — {@link InboxService} loads
 * {@link InboxFacts} and the marks.
 */
public final class InboxRules {

    /** Refusals and returns stay on the screen this long (unless marked «Разобрано»). */
    public static final int RETURNS_DAYS = 14;

    /** An online payment unconfirmed (or a refund not made) for longer than this is shown as overdue. */
    static final Duration PAYMENT_OVERDUE = Duration.ofHours(3);

    /** Subtitle of a {@link InboxItemType#PAYMENT} row: paid online, the order still waits for an admin. */
    public static final String PAID_CONFIRM = "Оплачен онлайн — подтвердите заказ";
    /** Subtitle of a {@link InboxItemType#PAYMENT} row: cancelled after payment, money not returned yet. */
    public static final String PAID_REFUND = "Оплачен, но отменён — верните деньги";
    /** Subtitle prefix of a {@link InboxItemType#PAYMENT} row: the customer asks to cancel a paid order. */
    public static final String CANCEL_REQUEST = "Запрос отмены — одобрите или отклоните";
    /** A customer waiting for an answer longer than this is shown as overdue. */
    static final Duration CHAT_OVERDUE = Duration.ofHours(2);

    /** Thresholds from «Настройки» (group «Внимание»). */
    public record Thresholds(int newStaleHours, int approvedStaleHours) {
    }

    private static final Map<String, String> REASON_LABEL = Map.of(
            "NO_RESPONSE", "не отвечает",
            "CHANGED_MIND", "передумал(а)",
            "OUT_OF_STOCK", "нет в наличии",
            "DUPLICATE", "дубль",
            "NOT_PAID", "не оплачен",
            "PAYMENT_TIMEOUT", "не оплачен за сутки",
            "REFUSED_AT_POST", "отказ на почте",
            "RETURNED", "возврат",
            "MERGED", "объединён с другим",
            "OTHER", "другое");

    private InboxRules() {
    }

    /**
     * Builds the screen.
     *
     * @param marks owner's marks keyed by {@link InboxMark#key}
     */
    public static Inbox build(InboxFacts facts, Map<String, InboxMark> marks, Thresholds t) {
        return build(facts, marks, t, List.of());
    }

    /**
     * Same, plus rows built elsewhere (support threads — {@code SupportInboxSource}); they go into
     * the group of their {@code type} and obey the same marks, sorting and counting.
     */
    public static Inbox build(InboxFacts facts, Map<String, InboxMark> marks, Thresholds t, List<Item> extra) {
        Instant now = facts.now();
        Map<InboxItemType, List<Item>> all = new EnumMap<>(InboxItemType.class);
        for (InboxItemType type : InboxItemType.values()) {
            all.put(type, new ArrayList<>());
        }
        for (Item it : extra == null ? List.<Item>of() : extra) {
            InboxItemType type = InboxItemType.parse(it.type());
            if (type != null) {
                all.get(type).add(it);
            }
        }

        Map<String, InboxOrderRow> byId = new HashMap<>();
        for (InboxOrderRow o : facts.orders()) {
            byId.put(o.id(), o);
            addOrderRows(all, o, now, t);
        }
        for (InboxChatRow c : facts.chats()) {
            if (c.unread() <= 0) {
                continue;
            }
            all.get(InboxItemType.CHAT).add(chat(c, byId.get(c.orderId()), now));
        }
        for (ReorderRow r : facts.runningOut()) {
            all.get(InboxItemType.LOW_STOCK).add(lowStock(r));
        }
        if (siteFailing(facts.site())) {
            all.get(InboxItemType.SITE_ERROR).add(siteError(facts.site(), now));
        }

        sortByUrgency(all);

        List<Group> groups = new ArrayList<>();
        int total = 0;
        for (InboxItemType type : InboxItemType.values()) {
            List<Item> visible = new ArrayList<>();
            int snoozed = 0;
            for (Item it : all.get(type)) {
                InboxMark mark = marks.get(it.key());
                if (mark != null && mark.hides(it.version(), now)) {
                    if (mark.snoozedAt(now)) {
                        snoozed++;
                    }
                    continue;
                }
                visible.add(it);
            }
            total += visible.size();
            groups.add(new Group(type.name(), type.title(), type.hint(), type.dismissible(), visible.size(),
                    snoozed, visible));
        }
        return new Inbox(now, total, groups, t.newStaleHours(), t.approvedStaleHours(), RETURNS_DAYS);
    }

    /** The rows one order brings: payment, stale new / approved, unpaid approved, return. */
    private static void addOrderRows(Map<InboxItemType, List<Item>> all, InboxOrderRow o, Instant now, Thresholds t) {
        if (isCancelRequested(o)) {
            // Takes the place of "paid — confirm": the customer no longer wants the order.
            all.get(InboxItemType.PAYMENT).add(cancelRequest(o, now));
        } else if (isPaidAwaitingConfirm(o)) {
            all.get(InboxItemType.PAYMENT).add(paidConfirm(o, now));
        } else if (isPaidCancelled(o)) {
            all.get(InboxItemType.PAYMENT).add(paidRefund(o, now));
        }
        if (isNewStale(o, now, t.newStaleHours())) {
            all.get(InboxItemType.NEW_STALE).add(newStale(o, now, t.newStaleHours()));
        }
        if (isApprovedUnpaid(o, now)) {
            // More specific than «одобрен, не отправлен» — one row per order, not two.
            all.get(InboxItemType.APPROVED_UNPAID).add(approvedUnpaid(o, now));
        } else if (isApprovedStale(o, now, t.approvedStaleHours())) {
            all.get(InboxItemType.APPROVED_STALE).add(approvedStale(o, now, t.approvedStaleHours()));
        }
        if (isReturnEvent(o, now)) {
            all.get(InboxItemType.RETURN).add(returned(o, now));
        }
    }

    /** Most urgent first within a group: whoever waits longest; returns newest first; stock by days left. */
    private static void sortByUrgency(Map<InboxItemType, List<Item>> all) {
        Comparator<Item> oldestFirst = Comparator.comparing(Item::since,
                Comparator.nullsLast(Comparator.naturalOrder()));
        for (InboxItemType type : InboxItemType.values()) {
            List<Item> items = all.get(type);
            switch (type) {
                case RETURN -> items.sort(oldestFirst.reversed());
                case LOW_STOCK -> items.sort(Comparator.comparing(Item::daysToZero,
                        Comparator.nullsLast(Comparator.naturalOrder())));
                default -> items.sort(oldestFirst);
            }
        }
    }

    // ------------------------------------------------------------------ selection

    /** The customer asked to cancel a paid order that has not shipped: an admin approves or declines. */
    static boolean isCancelRequested(InboxOrderRow o) {
        return "PENDING".equals(o.cancelRequestStatus())
                && OrderTransitions.isOpen(o.status());
    }

    /** Paid online (monobank) and still NEW: the payment does not move the status, an admin confirms. */
    static boolean isPaidAwaitingConfirm(InboxOrderRow o) {
        return o.status() == OrderStatus.NEW && o.paidOnline() && o.paid() && o.receivedMinor() > 0;
    }

    /**
     * Paid online, then cancelled before it shipped, and not all of the money went back. Refusals
     * after shipping belong to {@link InboxItemType#RETURN}.
     */
    static boolean isPaidCancelled(InboxOrderRow o) {
        return o.status() == OrderStatus.REJECTED && o.paidOnline() && o.shippedAt() == null
                && o.refundedMinor() < o.receivedMinor();
    }

    /**
     * Approved, an online-payment order (it has a deadline), and the online part — the prepayment,
     * or the whole order for «Полная оплата онлайн» — has not arrived. A pending cancellation
     * request is shown in «Оплаты» instead. A paid order asked for more has until the deadline.
     */
    static boolean isApprovedUnpaid(InboxOrderRow o, Instant now) {
        boolean hasTime = o.paid() && o.paymentDueAt() != null && o.paymentDueAt().isAfter(now);
        return !hasTime && o.status() == OrderStatus.APPROVED && o.paymentDueAt() != null && onlineDue(o) > 0
                && !(o.paid() && o.balanceOnDelivery()) && !isCancelRequested(o);
    }

    /** What is still to pay online; the formula lives in {@link OrderMoney#amountDueMinor(long, long, long)}. */
    static long onlineDue(InboxOrderRow o) {
        return OrderMoney.amountDueMinor(o.totalMinor(), o.prepaymentMinor(), o.receivedMinor());
    }

    /** Not while it is «Отложен»: the admin has already agreed to wait for the money. */
    static boolean isNewStale(InboxOrderRow o, Instant now, int hours) {
        boolean postponed = o.paymentPostponed() && !o.paid() && o.receivedMinor() <= 0;
        return o.status() == OrderStatus.NEW && !postponed && o.createdAt() != null
                && !o.createdAt().isAfter(now.minus(Duration.ofHours(hours)));
    }

    static boolean isApprovedStale(InboxOrderRow o, Instant now, int hours) {
        Instant from = approvedFrom(o);
        return o.status() == OrderStatus.APPROVED && from != null
                && !from.isAfter(now.minus(Duration.ofHours(hours)));
    }

    /** Refused after it was shipped, or a return registered — within {@link #RETURNS_DAYS}. */
    static boolean isReturnEvent(InboxOrderRow o, Instant now) {
        return returnEventAt(o, now) != null;
    }

    static boolean siteFailing(SiteRevalidator.Status s) {
        return s != null && s.enabled() && s.lastErrorAt() != null
                && (s.lastSuccessAt() == null || s.lastErrorAt().isAfter(s.lastSuccessAt()));
    }

    private static Instant approvedFrom(InboxOrderRow o) {
        // Orders approved before status timestamps existed have no approved_at.
        return o.approvedAt() != null ? o.approvedAt() : o.createdAt();
    }

    private static boolean refusedAfterShipping(InboxOrderRow o) {
        return o.status() == OrderStatus.REJECTED && o.shippedAt() != null && o.rejectedAt() != null;
    }

    /** Time of the latest refusal/return event inside the window, or null. */
    private static Instant returnEventAt(InboxOrderRow o, Instant now) {
        Instant since = now.minus(Duration.ofDays(RETURNS_DAYS));
        Instant at = null;
        if (refusedAfterShipping(o) && !o.rejectedAt().isBefore(since)) {
            at = o.rejectedAt();
        }
        if (o.returnedAt() != null && !o.returnedAt().isBefore(since)
                && (at == null || o.returnedAt().isAfter(at))) {
            at = o.returnedAt();
        }
        return at;
    }

    // ------------------------------------------------------------------ rows

    private static Item paidConfirm(InboxOrderRow o, Instant now) {
        Instant since = o.paidAt() != null ? o.paidAt() : o.createdAt();
        boolean partial = o.receivedMinor() < o.totalMinor();
        return orderItem(InboxItemType.PAYMENT, o, "paid:" + version(since), PAID_CONFIRM,
                o.receivedMinor(), partial ? "предоплата" : "оплачено",
                null, since, now, overdue(since, now, PAYMENT_OVERDUE));
    }

    private static Item cancelRequest(InboxOrderRow o, Instant now) {
        Instant since = o.cancelRequestedAt() != null ? o.cancelRequestedAt() : o.createdAt();
        String reason = o.cancelRequestReason() == null || o.cancelRequestReason().isBlank()
                ? "" : " · " + shorten(o.cancelRequestReason(), 100);
        return orderItem(InboxItemType.PAYMENT, o, "cancel:" + version(since), CANCEL_REQUEST + reason,
                o.receivedMinor(), "оплачено", null, since, now, overdue(since, now, PAYMENT_OVERDUE));
    }

    private static Item paidRefund(InboxOrderRow o, Instant now) {
        Instant since = o.rejectedAt() != null ? o.rejectedAt() : o.createdAt();
        // The version follows the refunded amount too: a partial refund brings the row back.
        return orderItem(InboxItemType.PAYMENT, o, "refund:" + version(since) + ":" + o.refundedMinor(),
                PAID_REFUND, OrderMoney.netReceivedMinor(o.receivedMinor(), o.refundedMinor()), "вернуть",
                null, since, now, overdue(since, now, PAYMENT_OVERDUE));
    }

    private static Item newStale(InboxOrderRow o, Instant now, int hours) {
        return orderItem(InboxItemType.NEW_STALE, o, version(o.createdAt()), "Новый заказ ждёт одобрения",
                o.totalMinor(), null, null, o.createdAt(), now,
                overdue(o.createdAt(), now, Duration.ofHours(2L * hours)));
    }

    private static Item approvedStale(InboxOrderRow o, Instant now, int hours) {
        Instant from = approvedFrom(o);
        return orderItem(InboxItemType.APPROVED_STALE, o, version(from), "Одобрен, но ещё не отправлен",
                o.totalMinor(), null, null, from, now, overdue(from, now, Duration.ofHours(2L * hours)));
    }

    /** Subtitle of an {@link InboxItemType#APPROVED_UNPAID} row. */
    public static final String APPROVED_UNPAID_TEXT = "Одобрен, но онлайн-оплата не пришла";

    private static Item approvedUnpaid(InboxOrderRow o, Instant now) {
        Instant from = approvedFrom(o);
        boolean expired = !o.paymentDueAt().isAfter(now);
        // The version follows the received amount: a partial payment brings a snoozed row back.
        return orderItem(InboxItemType.APPROVED_UNPAID, o, version(from) + ":" + o.receivedMinor(),
                APPROVED_UNPAID_TEXT + (expired ? " · срок оплаты прошёл" : ""),
                onlineDue(o), o.prepaymentMinor() > 0 ? "предоплата" : "оплата",
                null, from, now, expired);
    }

    private static Item returned(InboxOrderRow o, Instant now) {
        Instant at = returnEventAt(o, now);
        boolean isReturn = o.returnedAt() != null && o.returnedAt().equals(at);
        String subtitle;
        Long amount;
        String note;
        if (isReturn) {
            subtitle = "Зарегистрирован возврат";
            amount = o.refundedMinor() > 0 ? o.refundedMinor() : null;
            note = amount == null ? null : "вернули покупателю";
        } else {
            String reason = o.rejectReasonCode() == null ? null : REASON_LABEL.get(o.rejectReasonCode());
            String text = o.rejectReason() != null && !o.rejectReason().isBlank() ? o.rejectReason().trim() : null;
            subtitle = "Отказ после отправки"
                    + (reason != null ? " · " + reason : "")
                    + (text != null && !text.equalsIgnoreCase(reason) ? " · " + shorten(text, 80) : "");
            amount = o.totalMinor();
            note = "сумма заказа";
        }
        return orderItem(InboxItemType.RETURN, o, version(at), subtitle, amount, note, null, at, now, false);
    }

    private static Item chat(InboxChatRow c, InboxOrderRow o, Instant now) {
        String title = o == null ? "Заказ #" + shortId(c.orderId()) : name(o);
        long wait = waitMinutes(c.firstUnreadAt(), now);
        return new Item(InboxMark.key(InboxItemType.CHAT, c.orderId()), InboxItemType.CHAT.name(), c.orderId(),
                String.valueOf(c.lastMessageId()), title,
                c.preview() == null || c.preview().isBlank() ? "Вложение" : shorten(c.preview(), 140),
                c.orderId(), shortId(c.orderId()), o == null ? null : o.status().name(),
                null, null, null, null, null, null, (int) Math.min(Integer.MAX_VALUE, c.unread()),
                c.firstUnreadAt(), wait, overdue(c.firstUnreadAt(), now, CHAT_OVERDUE));
    }

    private static Item lowStock(ReorderRow r) {
        String entity = r.variantId() == null ? r.productId() : r.productId() + ":" + r.variantId();
        String title = r.variantName() == null || r.variantName().isBlank()
                ? r.title() : r.title() + " — " + r.variantName();
        String subtitle;
        if (r.stock() <= 0) {
            subtitle = "Закончился · продавался " + r.sold30() + " шт. за 30 дн.";
        } else {
            long days = r.daysToZero() == null ? 0 : Math.max(1, Math.round(r.daysToZero()));
            subtitle = "Осталось " + r.stock() + " шт. · хватит на ~" + days + " дн.";
        }
        // Version = stock left: once it drops further (or is restocked and runs low again) the row is back.
        return new Item(InboxMark.key(InboxItemType.LOW_STOCK, entity), InboxItemType.LOW_STOCK.name(), entity,
                String.valueOf(r.stock()), title, subtitle, null, null, null, null, null,
                r.productId(), r.variantId(), r.stock(), r.daysToZero(), null, null, 0, r.stock() <= 0);
    }

    private static Item siteError(SiteRevalidator.Status s, Instant now) {
        String error = s.lastError() == null || s.lastError().isBlank() ? "неизвестная ошибка" : s.lastError();
        return new Item(InboxMark.key(InboxItemType.SITE_ERROR, "site"), InboxItemType.SITE_ERROR.name(), "site",
                version(s.lastErrorAt()), "Сайт не подхватил последние изменения", shorten(error, 200),
                null, null, null, null, null, null, null, null, null, null,
                s.lastErrorAt(), waitMinutes(s.lastErrorAt(), now), false);
    }

    private static Item orderItem(InboxItemType type, InboxOrderRow o, String version, String subtitle, Long amount,
                                  String amountNote, Integer unread, Instant since, Instant now, boolean overdue) {
        return new Item(InboxMark.key(type, o.id()), type.name(), o.id(), version, name(o), subtitle,
                o.id(), shortId(o.id()), o.status().name(), amount, amountNote, null, null, null, null, unread,
                since, waitMinutes(since, now), overdue);
    }

    // ------------------------------------------------------------------ helpers

    static String version(Instant at) {
        return at == null ? "0" : String.valueOf(at.toEpochMilli());
    }

    private static boolean overdue(Instant since, Instant now, Duration limit) {
        return since != null && Duration.between(since, now).compareTo(limit) >= 0;
    }

    private static long waitMinutes(Instant since, Instant now) {
        return since == null ? 0 : Math.max(0, Duration.between(since, now).toMinutes());
    }

    private static String name(InboxOrderRow o) {
        return o.customerName() == null || o.customerName().isBlank() ? "Без имени" : o.customerName().trim();
    }

    public static String shortId(String id) {
        return id == null ? null : id.length() >= 8 ? id.substring(0, 8) : id;
    }

    private static String shorten(String s, int max) {
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max - 1) + "…";
    }
}
