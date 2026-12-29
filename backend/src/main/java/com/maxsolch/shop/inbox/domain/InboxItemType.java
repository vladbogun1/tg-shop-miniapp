package com.maxsolch.shop.inbox.domain;

/**
 * Kinds of rows on the admin «Внимание» screen. One kind = one group; the declaration order IS the
 * order of urgency the groups are shown in (money first, the site last).
 */
public enum InboxItemType {

    /**
     * Money that needs an admin: an order paid online that still waits for confirmation, or a paid
     * order cancelled before shipping whose money has not gone back yet.
     */
    PAYMENT("Оплаты", "Оплаченные онлайн заказы ждут подтверждения; запросы отмены ждут решения; по отменённым после оплаты верните деньги.", "ORDER", false),
    /**
     * APPROVED although its online payment (prepayment or the whole order) never arrived: shipping it
     * means sending goods without the money that insures the parcel — an admin decides.
     */
    APPROVED_UNPAID("Одобрены, оплата не пришла", "Заказ одобрен, но онлайн-предоплата или оплата по нему не пришла — договоритесь с покупателем или отправьте осознанно.", "ORDER", false),
    /** Unread customer messages in an order chat. */
    CHAT("Непрочитанные чаты", "Покупатели ждут ответа в чате заказа.", "ORDER", false),
    /** Support threads (questions not tied to an order) waiting for a shop answer. */
    SUPPORT("Вопросы в поддержку", "Покупатели спрашивают о товарах или магазине и ждут ответа в «Поддержке».", "SUPPORT", false),
    /** A letter to a customer without Telegram did not go through; rows from {@code LetterInboxSource}. */
    LETTER("Письма не дошли", "Покупатель без Telegram не получил письмо о заказе — позвоните, исправьте e-mail в заказе и отправьте ссылку ещё раз.", "ORDER", true),
    /** NEW order nobody approved within {@code inbox.newStaleHours}. */
    NEW_STALE("Новые без одобрения", "Заказ ждёт одобрения дольше порога из «Настроек».", "ORDER", false),
    /** APPROVED order not shipped within {@code inbox.approvedStaleHours}. */
    APPROVED_STALE("Одобрены, не отправлены", "Заказ одобрен, но не отправлен дольше порога из «Настроек».", "ORDER", false),
    /** Refused at the post office after shipping, or a registered return (last 14 days). */
    RETURN("Отказы и возвраты", "Отказ после отправки или зарегистрированный возврат за 14 дней — проверьте посылку и деньги.", "ORDER", true),
    /** Nova Poshta parcels that need a look: refused, coming back, not found, waiting too long; rows from {@code ParcelInboxSource}. */
    PARCEL("Посылки", "Новая почта: отказ, возврат, ТТН не найдена, посылка долго лежит в отделении или не сдана — проверьте.", "ORDER", true),
    /** A product review waits for moderation (reviews.premoderation on); rows from {@code ReviewInboxSource}. */
    REVIEW("Отзывы на модерации", "Покупатели оставили отзывы — опубликуйте или скройте их в разделе «Отзывы».", "REVIEW", false),
    /**
     * A «Поставка с ИИ» draft is ready to check, or the AI failed on it; rows from {@code SupplyDraftInboxSource}.
     * Leaves once the draft is accepted or deleted.
     */
    SUPPLY_DRAFT("Поставки ждут проверки", "ИИ разобрал накладную — проверьте и примите поставку; если не справился — повторите или удалите черновик.", "SUPPLY_DRAFT", false),
    /** Runs out within {@code metrics.lowStockDays} at the current pace. */
    LOW_STOCK("Заканчиваются", "Запаса хватит меньше чем на порог из «Настроек» — пора дозаказать.", "PRODUCT", true),
    /** The Nova Poshta integration itself needs a look (sync / tracking failing, new codes…); rows from {@code NpSystemInboxSource}. */
    NP_SYSTEM("Новая почта: сбои", "Синхронизация, отслеживание или справочник Новой почты требуют внимания — посмотрите и при необходимости поправьте настройки.", "SITE", true),
    /** The last public-site rebuild failed. */
    SITE_ERROR("Сайт не обновился", "Последнее обновление сайта завершилось ошибкой — изменения могут не отображаться.", "SITE", true);

    private final String title;
    private final String hint;
    private final String auditEntityType;
    private final boolean dismissible;

    InboxItemType(String title, String hint, String auditEntityType, boolean dismissible) {
        this.title = title;
        this.hint = hint;
        this.auditEntityType = auditEntityType;
        this.dismissible = dismissible;
    }

    /** Russian group title. */
    public String title() {
        return title;
    }

    /** Russian one-line explanation under the group title. */
    public String hint() {
        return hint;
    }

    /** {@code admin_audit_log.entity_type} for «Разобрано». */
    public String auditEntityType() {
        return auditEntityType;
    }

    /**
     * Informational rows may be marked «Разобрано». The others disappear only once acted upon
     * (payment confirmed, chat read, order moved on) — they can merely be snoozed.
     */
    public boolean dismissible() {
        return dismissible;
    }

    /** Lenient parse for request bodies; null when unknown. */
    public static InboxItemType parse(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
