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

    private final DbLocks locks;
    private final OnlinePaymentService payments;
    private final PaymentInvoiceRepository invoices;
    private final MonobankGateway monobank;
    private final Clock clock;

    SumChangeGuard(DbLocks locks, OnlinePaymentService payments, PaymentInvoiceRepository invoices,
                   MonobankGateway monobank, Clock clock) {
        this.locks = locks;
        this.payments = payments;
        this.invoices = invoices;
        this.monobank = monobank;
        this.clock = clock;
    }

    <T> T change(byte[] orderId, Supplier<T> change) {
        if (!monobank.isEnabled()) {
            return change.get();
        }
        DbLocks.Held held = locks.lockWaiting(OnlinePaymentService.START_LOCK + UuidUtil.toString(orderId),
                        OnlinePaymentService.START_LOCK_TTL, WAIT)
                .orElseThrow(() -> new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED));
        Instant bankUntil = clock.instant().plus(BANK_BUDGET);
        try {
            for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
                if (inv.isOpen()) {
                    requireTimeLeft(bankUntil);
                    settle(inv);
                }
            }
            requireTimeLeft(bankUntil);
            held.extend(OnlinePaymentService.START_LOCK_TTL);
            return change.get();
        } finally {
            release(held);
        }
    }

    private void requireTimeLeft(Instant until) {
        if (clock.instant().isAfter(until)) {
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
    }

    /**
     * What the bank says about the page now, never our own idea of it (an expired page may have been paid, with the
     * webhook lost): taken money is credited to the old sum, a live page is closed, a payment still being processed
     * makes the change itself refuse. No answer means the old sum may still arrive.
     */
    private void settle(PaymentInvoice inv) {
        try {
            MonobankInvoiceStatus now = monobank.status(inv.getExternalId());
            payments.applyStatus(now);
            if (PaymentInvoice.CREATED.equals(now.status())) {
                monobank.remove(inv.getExternalId());
                payments.refresh(inv);
            }
        } catch (MonobankGateway.MonobankException e) {
            log.warn("invoice {} is not settled, the order keeps its sum: {}", inv.getExternalId(), e.getMessage());
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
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
