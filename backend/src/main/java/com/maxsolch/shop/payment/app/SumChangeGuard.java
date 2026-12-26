package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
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
    /** The bank counts the life of a page from its own creation of it, a little later than our {@code expiresAt}. */
    private static final Duration BANK_LAG = Duration.ofMinutes(10);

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
        try {
            // A payment the bank has already taken is credited to the old sum first; one it is still processing
            // makes the change itself refuse.
            payments.refreshOrder(orderId);
            invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream().filter(this::canBePaid).forEach(this::close);
            return change.get();
        } finally {
            release(held);
        }
    }

    private boolean canBePaid(PaymentInvoice i) {
        return PaymentInvoice.CREATED.equals(i.getStatus())
                && (i.getExpiresAt() == null || i.getExpiresAt().plus(BANK_LAG).isAfter(clock.instant()));
    }

    private void close(PaymentInvoice inv) {
        try {
            monobank.remove(inv.getExternalId());
        } catch (MonobankGateway.MonobankException e) {
            // Paid a second ago, or the bank does not answer: either way the old sum may still arrive.
            log.warn("monobank remove {} failed, the order keeps its sum: {}", inv.getExternalId(), e.getMessage());
            payments.refresh(inv);
            throw new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED);
        }
        payments.refresh(inv);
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
