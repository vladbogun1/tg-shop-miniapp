package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.app.OnlinePaymentService.StartedPayment;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** The bank's pages an order already has: which one is still good, and that the others cannot take a second payment. */
final class PaymentPages {

    private final PaymentInvoiceRepository invoices;
    /** Closes a page and re-reads its state; false = the bank did not confirm it. */
    private final Predicate<PaymentInvoice> close;

    PaymentPages(PaymentInvoiceRepository invoices, Predicate<PaymentInvoice> close) {
        this.invoices = invoices;
        this.close = close;
    }

    /**
     * A live page of the order for the same amount and display, if there is one; otherwise the outdated pages (other
     * amount / about to expire) are closed so nobody pays twice. A payment the bank is processing blocks a new one.
     */
    Optional<StartedPayment> reuse(Order order, long amount, String display, Instant now) {
        List<PaymentInvoice> existing = invoices.findByOrderIdOrderByCreatedAtDesc(order.getId());
        for (PaymentInvoice inv : existing) {
            if (PaymentInvoice.PROCESSING.equals(inv.getStatus()) || PaymentInvoice.HOLD.equals(inv.getStatus())) {
                throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
            }
            if (inv.isPayable(now) && inv.getAmountMinor() == amount && display.equals(inv.getDisplayType())) {
                return Optional.of(started(inv));
            }
        }
        for (PaymentInvoice inv : existing) {
            if (order.isGuest()) {
                Optional<StartedPayment> same = closeForGuest(inv, amount, now);
                if (same.isPresent()) {
                    return same;
                }
            } else if (PaymentInvoice.CREATED.equals(inv.getStatus())) {
                close.test(inv);
            }
        }
        return Optional.empty();
    }

    /**
     * There is nobody to write to about a guest's double payment, so another page opens only when this one is closed
     * for certain. After a declined card the page still takes money until it expires: when the bank does not close it,
     * the customer goes on with this very page.
     */
    private Optional<StartedPayment> closeForGuest(PaymentInvoice inv, long amount, Instant now) {
        boolean declined = PaymentInvoice.FAILURE.equals(inv.getStatus())
                && (inv.getExpiresAt() == null || inv.getExpiresAt().isAfter(now));
        if (!declined && !PaymentInvoice.CREATED.equals(inv.getStatus())) {
            return Optional.empty();
        }
        boolean confirmed = close.test(inv);
        String after = invoices.findById(inv.getId()).map(PaymentInvoice::getStatus).orElse(null);
        if (PaymentInvoice.EXPIRED.equals(after)) {
            return Optional.empty();
        }
        if (declined && PaymentInvoice.FAILURE.equals(after)) {
            if (confirmed) {
                return Optional.empty();
            }
            if (inv.getAmountMinor() == amount) {
                return Optional.of(started(inv));
            }
        }
        // Paid this second, or the bank did not answer.
        throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
    }

    private static StartedPayment started(PaymentInvoice inv) {
        return new StartedPayment(inv.getExternalId(), inv.getPageUrl(), inv.getAmountMinor(), inv.getExpiresAt());
    }
}
