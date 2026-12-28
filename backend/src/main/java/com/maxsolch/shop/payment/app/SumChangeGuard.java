package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.MonobankInvoiceStatus;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Lets the sum of an order change only while nobody can pay the old one: the open payment pages are closed at the
 * bank BEFORE the change, and no new page can be opened until it is over (the lock of payment starts). Closing them
 * after the change would leave a moment when the bank takes the old amount for an order that is cheaper already.
 * Calls the bank, so never inside a database transaction.
 */
@Slf4j
@Component
class SumChangeGuard {

    private static final Duration WAIT = Duration.ofSeconds(15);
    /** The bank calls take no longer than this, so that the lock still has time left for the change itself. */
    private static final Duration BANK_BUDGET = OnlinePaymentService.START_LOCK_TTL.dividedBy(2);
    /** The bank counts the life of a page from its own creation of it, a little later than our {@code expiresAt}. */
    private static final Duration BANK_LAG = Duration.ofMinutes(10);
    /** The page takes no money any more; a page of any other status, a new one of the bank too, is asked about. */
    private static final Set<String> OVER = Set.of(PaymentInvoice.EXPIRED, PaymentInvoice.SUCCESS,
            PaymentInvoice.REVERSED);
    private static final Set<String> KNOWN = Set.of(PaymentInvoice.CREATED, PaymentInvoice.FAILURE,
            PaymentInvoice.EXPIRED, PaymentInvoice.SUCCESS, PaymentInvoice.REVERSED);

    private final DbLocks locks;
    private final OnlinePaymentService payments;
    private final PaymentInvoiceRepository invoices;
    private final Cashiers cashiers;
    private final Clock clock;

    SumChangeGuard(DbLocks locks, OnlinePaymentService payments, PaymentInvoiceRepository invoices,
                   Cashiers cashiers, Clock clock) {
        this.locks = locks;
        this.payments = payments;
        this.invoices = invoices;
        this.cashiers = cashiers;
        this.clock = clock;
    }

    <T> T change(byte[] orderId, Supplier<T> change) {
        if (!cashiers.anyEnabled()) {
            // The bank keeps the pages opened before the token was gone, and there is nobody to close them.
            if (invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream().anyMatch(SumChangeGuard::unsettled)) {
                throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
            }
            return change.get();
        }
        DbLocks.Held held = locks.lockWaiting(OnlinePaymentService.START_LOCK + UuidUtil.toString(orderId),
                        OnlinePaymentService.START_LOCK_TTL, WAIT)
                .orElseThrow(() -> new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED));
        Instant bankUntil = clock.instant().plus(BANK_BUDGET);
        try {
            for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
                if (unsettled(inv)) {
                    requireTimeLeft(bankUntil);
                    settle(inv);
                }
            }
            requireTimeLeft(bankUntil);
            if (!held.extend(OnlinePaymentService.START_LOCK_TTL)) {
                throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
            }
            return change.get();
        } finally {
            release(held);
        }
    }

    private static boolean unsettled(PaymentInvoice inv) {
        return !OVER.contains(inv.getStatus());
    }

    private void requireTimeLeft(Instant until) {
        if (clock.instant().isAfter(until)) {
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
    }

    /**
     * Leaves the page unable to take the old sum. Only what the bank says now counts, never our own idea of the page
     * (an expired one may have been paid, with the webhook lost): taken money is credited to the old sum first, a page
     * that still takes money is closed. Anything unclear means the old sum may still arrive.
     */
    private void settle(PaymentInvoice inv) {
        try {
            if (takesMoney(inv, bankStatus(inv))) {
                cashiers.of(inv).api().remove(inv.getExternalId());
                if (PaymentInvoice.CREATED.equals(bankStatus(inv))) {
                    throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
                }
            }
        } catch (MonobankGateway.MonobankException e) {
            log.warn("invoice {} is not settled, the order keeps its sum: {}", inv.getExternalId(), e.getMessage());
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
    }

    /** After a failed attempt the customer may pay on the same page again, until it expires. */
    private boolean takesMoney(PaymentInvoice inv, String status) {
        return PaymentInvoice.CREATED.equals(status) || PaymentInvoice.FAILURE.equals(status)
                && (inv.getExpiresAt() == null || inv.getExpiresAt().plus(BANK_LAG).isAfter(clock.instant()));
    }

    /** The bank's status of the page, recorded by us; refuses when it is not a clear one or did not get recorded. */
    private String bankStatus(PaymentInvoice inv) {
        MonobankInvoiceStatus answer = cashiers.of(inv).api().status(inv.getExternalId());
        // An answer that does not name the page is not applied: our record may match it by chance.
        boolean applied = payments.applyStatus(answer) && inv.getExternalId().equals(answer.invoiceId());
        String status = applied ? answer.status() : null;
        if (PaymentInvoice.PROCESSING.equals(status) || PaymentInvoice.HOLD.equals(status)) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
        }
        String recorded = invoices.findById(inv.getId()).map(PaymentInvoice::getStatus).orElse(null);
        if (status == null || !KNOWN.contains(status) || !status.equals(recorded)) {
            log.warn("invoice {}: the bank says {}, recorded {} - the order keeps its sum", inv.getExternalId(), status,
                    recorded);
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
        return status;
    }

    /** The change is saved by now: a failure here must not look like a failed change (the lock expires by itself). */
    private static void release(DbLocks.Held held) {
        try {
            held.release();
        } catch (RuntimeException e) {
            log.warn("payment-start lock is not released, it will expire: {}", e.getMessage());
        }
    }
}
