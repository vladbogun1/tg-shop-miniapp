package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.MonobankInvoiceStatus;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.order.domain.OrderMoney;

import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.payment.infra.PaymentProperties;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.journal.app.ActivityLog;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;


/**
 * Online payment of orders through monobank acquiring.
 *
 * <ul>
 *   <li>{@link #start} — gives the customer a payment page for what is due now (the whole order or
 *       the prepayment), reusing a live one.</li>
 *   <li>{@link #applyStatus} — the one place where a monobank status (webhook or poll) changes our
 *       data. Idempotent, ignores stale (out-of-order) states, credits a success exactly once and
 *       books refunds from {@code finalAmount}.</li>
 * </ul>
 * Refunds are asked for in {@link OnlineRefunds}.
 * monobank is never called inside a database transaction.
 */
@Slf4j
@Service
public class OnlinePaymentService {

    /** Where the customer paid from — decides where the payment page sends them back. */
    public enum ReturnTo { SITE, MINIAPP }

    public record StartedPayment(String invoiceId, String pageUrl, long amountMinor, Instant expiresAt) {
    }

    private final Cashiers cashiers;
    private final PaymentInvoiceRepository invoices;
    private final OrderLookup orders;
    private final PaymentProperties props;
    private final PaymentStatusApplier applier;
    /** «Журнал → Бот и сайт». */
    private final ActivityLog activity;
    private final Clock clock;
    private final PaymentReturnUrls urls;
    static final String START_LOCK = "payment-start:";
    static final java.time.Duration START_LOCK_TTL = java.time.Duration.ofMinutes(2);
    private static final java.time.Duration START_LOCK_WAIT = java.time.Duration.ofSeconds(30);
    private final DbLocks locks;
    private final CashierInvoices issued;

    public OnlinePaymentService(Cashiers cashiers, PaymentInvoiceRepository invoices, OrderLookup orders,
                                PaymentProperties props,
                                PaymentStatusApplier applier,
                                ActivityLog activity, Clock clock, DbLocks locks, CashierInvoices issued) {
        this.issued = issued;
        this.locks = locks;
        this.cashiers = cashiers;
        this.invoices = invoices;
        this.orders = orders;
        this.props = props;
        this.urls = new PaymentReturnUrls(props);
        this.applier = applier;
        this.activity = activity;
        this.clock = clock;
    }

    private void journal(ActivityLog.Entry entry) {
        activity.record(entry);
    }

    public boolean isEnabled() {
        return cashiers.anyEnabled();
    }

    /** Is there such a cashier: a webhook address with any other id is nobody's. */
    boolean knowsCashier(String cashierId) {
        return cashiers.byId(cashierId).isPresent();
    }

    // ------------------------------------------------------------------ start

    public StartedPayment start(byte[] orderId, ReturnTo returnTo, String locale) {
        return start(orderId, returnTo, locale, false);
    }

    /**
     * @param embedded the page is shown inside our modal (iframe) instead of a redirect / new window
     */
    public StartedPayment start(byte[] orderId, ReturnTo returnTo, String locale, boolean embedded) {
        if (!isEnabled()) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_UNAVAILABLE);
        }
        String key = UuidUtil.toString(orderId);
        // One start per order at a time, across backend instances (double tap -> one invoice). The lock lives in the
        // database on its own, outside any transaction: the monobank call below must not run inside one.
        try (DbLocks.Held held = locks.lockWaiting(START_LOCK + key, START_LOCK_TTL, START_LOCK_WAIT)
                .orElseThrow(() -> new DomainException.Conflict(PaymentError.PAYMENT_UNAVAILABLE))) {
            return startLocked(held, orderId, returnTo, locale, embedded);
        }
    }

    private StartedPayment startLocked(DbLocks.Held held, byte[] orderId, ReturnTo returnTo, String locale,
                                       boolean embedded) {
        String display = embedded ? "iframe" : "page";
        Instant now = clock.instant();
        String key = UuidUtil.toString(orderId);
        Due due = due(orderId, now);
        Optional<StartedPayment> live = liveInvoice(due.cashier(), orderId, due.amount(), display, now);
        if (live.isPresent()) {
            return live.get();
        }
        if (closeOutdated(orderId, due.cashier(), now)) {
            due = due(orderId, now); // one of the pages may have been paid just before it was closed
        }
        Order order = due.order();
        Cashiers.Cashier cashier = due.cashier();
        long amount = due.amount();

        Instant expiresAt = now.plus(Duration.ofMinutes(Math.max(5, props.getPayment().getInvoiceTtlMinutes())));
        if (due.deadline() && order.getPaymentDueAt().isBefore(expiresAt)) {
            // monobank must not take money after we have cancelled the order.
            expiresAt = order.getPaymentDueAt();
        }
        long validity = Math.max(60, Duration.between(now, expiresAt).toSeconds());
        String shortId = key.substring(0, 8);
        List<MonobankGateway.BasketItem> basket = PaymentBasket.of(order, amount, shortId, cashier.taxCodes(),
                invoices.findByOrderIdOrderByCreatedAtDesc(orderId));
        // Lost while old pages were being closed: the sum read above may have changed since (SumChangeGuard).
        if (!held.extend(START_LOCK_TTL)) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_UNAVAILABLE);
        }
        MonobankGateway.CreatedInvoice created = createInvoice(cashier.api(), new MonobankGateway.CreateInvoice(
                amount, key,
                "Оплата замовлення #" + shortId + " — ChiSetup",
                basket,
                urls.redirectUrl(order, returnTo, locale, embedded), urls.webhookUrl(cashier),
                validity, embedded), orderId, returnTo);
        PaymentInvoice inv = PaymentInvoice.open(orderId, UuidUtil.toBytes(cashier.id()), created.invoiceId(), amount,
                created.pageUrl(), display, PaymentBasket.toJson(basket), now.plusSeconds(validity));
        if (!issued.save(cashier, inv)) {
            closeUnsaved(cashier, created.invoiceId());
            throw new DomainException.Conflict(PaymentError.PAYMENT_FAILED);
        }
        log.info("monobank invoice {} for order {}: {} kop", created.invoiceId(), key, amount);
        journal(ActivityLog.Entry.of(ActivityLog.PAYMENT, "INVOICE_CREATED").order(orderId)
                .text("Счёт monobank на " + MoneyFormat.amount(amount) + " грн" + (order.getReceivedMinor() > 0
                        ? " (доплата)" : amount < order.getTotalMinor() ? " (предоплата)" : "")
                        + " · " + (returnTo == ReturnTo.SITE ? "сайт" : "Mini App")
                        + (embedded ? ", в окне" : ""))
                .detail("invoice", created.invoiceId()).detail("amountMinor", amount)
                .detail("returnTo", returnTo).detail("display", display)
                .detail("expiresAt", inv.getExpiresAt()));
        return new StartedPayment(inv.getExternalId(), inv.getPageUrl(), amount, inv.getExpiresAt());
    }

    /** What the order may be asked to pay now, and into which cashier. */
    private record Due(Order order, Cashiers.Cashier cashier, long amount, boolean deadline) {
    }

    private Due due(byte[] orderId, Instant now) {
        Order order = orders.findWithItems(orderId)
                .orElseThrow(() -> new DomainException.BadRequest(PaymentError.ORDER_NOT_FOUND_CUSTOMER));
        if (order.getStatus() == OrderStatus.REJECTED
                && "PAYMENT_TIMEOUT".equals(order.getRejectReasonCode())) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_EXPIRED);
        }
        Cashiers.Cashier cashier = cashiers.forOrder(order);
        if (!cashier.api().isEnabled()) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_UNAVAILABLE);
        }
        long amount = OrderMoney.amountDueMinor(order);
        if (order.getStatus() == OrderStatus.REJECTED || order.getStatus() == OrderStatus.DELIVERED || amount <= 0) {
            throw new DomainException.Conflict(PaymentError.NOT_PAYABLE);
        }
        // The deadline binds a NEW order only (it is auto-cancelled after it). Once an admin approved the
        // order, the customer may pay late (they may have agreed in the chat) until the admin rejects it.
        // A paid order is never auto-cancelled, so a top-up for an added item has no deadline either.
        boolean deadlineApplies = order.getStatus() == OrderStatus.NEW && order.getPaymentDueAt() != null
                && !order.isPaid();
        if (deadlineApplies && !order.getPaymentDueAt().isAfter(now)) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_EXPIRED);
        }

        return new Due(order, cashier, amount, deadlineApplies);
    }

    /** A live page of the same cashier, amount and display. A payment the bank is processing blocks a new one. */
    private Optional<StartedPayment> liveInvoice(Cashiers.Cashier cashier, byte[] orderId, long amount,
                                                      String display, Instant now) {
        requireNothingInFlight(orderId);
        for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
            if (cashier.issued(inv) && inv.isPayable(now) && inv.getAmountMinor() == amount && display.equals(inv.getDisplayType())) {
                return Optional.of(new StartedPayment(inv.getExternalId(), inv.getPageUrl(), inv.getAmountMinor(),
                        inv.getExpiresAt()));
            }
        }
        return Optional.empty();
    }

    /**
     * Closes the outdated pages (another seller or amount, about to expire) so that nobody pays twice. One of another
     * cashier must really be closed, even after a refused card (it still takes another one): paid later, it would make
     * the order two sellers' income.
     *
     * @return whether there was any: the order may have been paid by now
     */
    private boolean closeOutdated(byte[] orderId, Cashiers.Cashier cashier, Instant now) {
        List<PaymentInvoice> outdated = invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(i -> PaymentInvoice.CREATED.equals(i.getStatus()) || !cashier.issued(i) && mayTakeAnotherCard(i, now))
                .toList();
        if (outdated.isEmpty()) {
            return false;
        }
        Set<String> notClosed = new HashSet<>();
        for (PaymentInvoice i : outdated) {
            if (!removeQuietly(i) && !cashier.issued(i)) {
                notClosed.add(i.getExternalId());
            }
        }
        requireNothingInFlight(orderId);
        // The bank may have refused because the page is over anyway: then its status, asked for just now, says so.
        if (invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream().anyMatch(i -> notClosed.contains(i.getExternalId())
                && (PaymentInvoice.CREATED.equals(i.getStatus()) || mayTakeAnotherCard(i, now)))) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_UNAVAILABLE);
        }
        return true;
    }

    private static boolean mayTakeAnotherCard(PaymentInvoice i, Instant now) {
        return PaymentInvoice.FAILURE.equals(i.getStatus()) && i.getExpiresAt() != null
                && i.getExpiresAt().plus(SumChangeGuard.BANK_LAG).isAfter(now);
    }

    private void requireNothingInFlight(byte[] orderId) {
        if (hasPaymentInFlight(orderId)) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
        }
    }

    /** Its cashier got another token meanwhile, so nobody could follow this page: nobody may pay on it either. */
    private static void closeUnsaved(Cashiers.Cashier cashier, String invoiceId) {
        try {
            cashier.api().remove(invoiceId);
        } catch (MonobankGateway.MonobankException e) {
            log.error("monobank invoice {} of cashier {} is not saved and not closed: {}", invoiceId, cashier.id(), e.getMessage());
        }
    }

    /** monobank asked for the invoice; a refusal is journalled and turns into PAYMENT_FAILED. */
    private MonobankGateway.CreatedInvoice createInvoice(MonobankGateway mono, MonobankGateway.CreateInvoice request,
                                                         byte[] orderId, ReturnTo returnTo) {
        long amount = request.amount();
        MonobankGateway.CreatedInvoice created;
        try {
            created = mono.createInvoice(request);
        } catch (MonobankGateway.MonobankException e) {
            log.warn("monobank invoice/create failed for order {}: {}", request.reference(), e.getMessage());
            journal(ActivityLog.Entry.of(ActivityLog.PAYMENT,
                            "INVOICE_CREATE_FAILED").order(orderId)
                    .text("monobank не создал счёт на " + MoneyFormat.amount(amount) + " грн")
                    .detail("amountMinor", amount).detail("returnTo", returnTo)
                    .failed("MONOBANK_ERROR", e.getMessage()));
            throw new DomainException.Conflict(PaymentError.PAYMENT_FAILED);
        }
        if (created.invoiceId() == null || created.pageUrl() == null) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_FAILED);
        }
        return created;
    }

    // ------------------------------------------------------------------ status

    /** Applies a monobank state (webhook body or poll) — see {@link PaymentStatusApplier}. */
    public boolean applyStatus(MonobankInvoiceStatus st) {
        return applier.apply(st);
    }

    /** The same from a webhook: a merchant speaks only for the invoices of its own cashier. */
    void applyWebhook(String cashierId, MonobankInvoiceStatus st) {
        boolean foreign = invoices.findByProviderAndExternalId(PaymentInvoice.PROVIDER_MONOBANK, st.invoiceId())
                .filter(i -> !cashierId.equals(Cashiers.idOf(i))).isPresent();
        if (foreign) {
            log.error("monobank webhook of cashier {} names invoice {} of another one: ignored", cashierId, st.invoiceId());
            return;
        }
        applyStatus(st);
    }

    /**
     * Polls monobank for one invoice and applies the answer.
     *
     * @return false when the bank did not say: the invoice may be paid without us knowing
     */
    public boolean refresh(PaymentInvoice inv) {
        try {
            applyStatus(cashiers.of(inv).api().status(inv.getExternalId()));
            return true;
        } catch (MonobankGateway.MonobankException e) {
            log.warn("monobank status {} failed: {}", inv.getExternalId(), e.getMessage());
            return false;
        }
    }

    /**
     * Polls every invoice of the order whose status may still change.
     *
     * @return false when the state of at least one of them is still unknown
     */
    public boolean refreshOrder(byte[] orderId) {
        boolean known = true;
        for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
            if (inv.isOpen() || inv.getRefundPendingUntil() != null) {
                known &= refresh(inv);
            }
        }
        return known;
    }

    // ------------------------------------------------------------------ close

    /** Closes the payment pages of an order that will not be paid any more (cancelled). */
    public void closeOpenInvoices(byte[] orderId) {
        if (!isEnabled()) {
            return;
        }
        for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
            if (PaymentInvoice.CREATED.equals(inv.getStatus())) {
                removeQuietly(inv);
            }
        }
    }

    /** @return whether the bank agreed to close the page */
    private boolean removeQuietly(PaymentInvoice inv) {
        boolean closed = true;
        try {
            cashiers.of(inv).api().remove(inv.getExternalId());
        } catch (MonobankGateway.MonobankException e) {
            closed = false;
            log.debug("monobank remove {} failed: {}", inv.getExternalId(), e.getMessage());
        }
        // Re-read the real state: if it was paid a second ago, that must still be credited.
        refresh(inv);
        return closed;
    }

    /** Is there a payment the bank is still processing (do not cancel the order under it)? */
    public boolean hasPaymentInFlight(byte[] orderId) {
        return invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .anyMatch(i -> PaymentInvoice.PROCESSING.equals(i.getStatus()) || PaymentInvoice.HOLD.equals(i.getStatus()));
    }
}
