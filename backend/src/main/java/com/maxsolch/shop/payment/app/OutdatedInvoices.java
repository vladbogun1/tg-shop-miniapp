package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Payment pages opened for a sum the order no longer has: after the admin changed the goods or the discount the
 * customer must not pay the old amount. Calls the bank, so never inside a database transaction.
 */
@Slf4j
@Component
class OutdatedInvoices {

    /** A payment being started right now read the order before the change: its page has to appear first, then it is closed. */
    private static final Duration WAIT = Duration.ofSeconds(15);

    private final DbLocks locks;
    private final OnlinePaymentService payments;
    private final PaymentInvoiceRepository invoices;
    private final MonobankGateway monobank;

    OutdatedInvoices(DbLocks locks, OnlinePaymentService payments, PaymentInvoiceRepository invoices,
                     MonobankGateway monobank) {
        this.locks = locks;
        this.payments = payments;
        this.invoices = invoices;
        this.monobank = monobank;
    }

    void close(byte[] orderId, long amountDueMinor) {
        if (!monobank.isEnabled()) {
            return;
        }
        String key = UuidUtil.toString(orderId);
        Optional<DbLocks.Held> held = locks.lockWaiting(OnlinePaymentService.START_LOCK + key,
                OnlinePaymentService.START_LOCK_TTL, WAIT);
        if (held.isEmpty()) {
            log.warn("order {}: a payment start holds the lock, closing its outdated invoices without it", key);
        }
        try {
            invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                    .filter(i -> PaymentInvoice.CREATED.equals(i.getStatus()) && i.getAmountMinor() != amountDueMinor)
                    .forEach(payments::removeQuietly);
        } finally {
            held.ifPresent(DbLocks.Held::release);
        }
    }
}
