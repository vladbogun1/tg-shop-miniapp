package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.app.OnlinePaymentService.StartedPayment;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** The bank's pages an order already has: which one is still good, and that the others cannot take a second payment. */
final class PaymentPages {

    /**
     * How closing a page went.
     *
     * @param agreed the bank agreed to close it
     * @param known  the bank told its state after that
     */
    record Closing(boolean agreed, boolean known) {
    }

    private final PaymentInvoiceRepository invoices;
    /** Closes a page at the bank and records its state after that. */
    private final Function<PaymentInvoice, Closing> close;

    PaymentPages(PaymentInvoiceRepository invoices, Function<PaymentInvoice, Closing> close) {
        this.invoices = invoices;
        this.close = close;
    }

    /** A live page of the same cashier, amount and display. A payment the bank is processing blocks a new one. */
    Optional<StartedPayment> live(Cashiers.Cashier cashier, byte[] orderId, long amount, String display, Instant now) {
        requireNothingInFlight(orderId);
        return invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(i -> cashier.issued(i) && i.isPayable(now) && i.getAmountMinor() == amount
                        && display.equals(i.getDisplayType()))
                .findFirst().map(PaymentPages::started);
    }

    /**
     * Closes the outdated pages (another seller or amount, about to expire) so that nobody pays twice. One of another
     * cashier must really be closed, even after a refused card (it still takes another one): paid later, it would make
     * the order two sellers' income.
     *
     * @return whether there was any: the order may have been paid by now
     */
    boolean closeOutdated(Cashiers.Cashier cashier, byte[] orderId, Instant now) {
        List<PaymentInvoice> outdated = invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(i -> PaymentInvoice.CREATED.equals(i.getStatus()) || !cashier.issued(i) && mayTakeAnotherCard(i, now))
                .toList();
        if (outdated.isEmpty()) {
            return false;
        }
        Set<String> notClosed = new HashSet<>();
        for (PaymentInvoice i : outdated) {
            if (!close.apply(i).agreed() && !cashier.issued(i)) {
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

    /**
     * The same for a guest, but stricter: there is nobody to write to about a double payment, so another page opens
     * only when every earlier one is closed for certain. After a declined card the page still takes money until it
     * expires: when the bank does not close it, the customer goes on with this very page.
     *
     * @return the page to go on with, if one could not be closed
     */
    Optional<StartedPayment> closeForGuest(Cashiers.Cashier cashier, byte[] orderId, long amount, Instant now) {
        for (PaymentInvoice inv : invoices.findByOrderIdOrderByCreatedAtDesc(orderId)) {
            boolean declined = mayTakeAnotherCard(inv, now)
                    || PaymentInvoice.FAILURE.equals(inv.getStatus()) && inv.getExpiresAt() == null;
            if (!declined && !PaymentInvoice.CREATED.equals(inv.getStatus())) {
                continue;
            }
            Closing closing = close.apply(inv);
            String after = invoices.findById(inv.getId()).map(PaymentInvoice::getStatus).orElse(null);
            boolean stillDeclined = declined && PaymentInvoice.FAILURE.equals(after);
            if (PaymentInvoice.EXPIRED.equals(after) || stillDeclined && closing.agreed() && closing.known()) {
                continue;
            }
            if (stillDeclined && inv.getAmountMinor() == amount && cashier.issued(inv)
                    && (inv.getExpiresAt() == null || inv.getExpiresAt().isAfter(now))) {
                return Optional.of(started(inv));
            }
            // Paid this second, or the bank did not answer.
            throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
        }
        return Optional.empty();
    }

    /** Is there a payment the bank is still processing. */
    boolean inFlight(byte[] orderId) {
        return invoices.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .anyMatch(i -> PaymentInvoice.PROCESSING.equals(i.getStatus()) || PaymentInvoice.HOLD.equals(i.getStatus()));
    }

    private void requireNothingInFlight(byte[] orderId) {
        if (inFlight(orderId)) {
            throw new DomainException.Conflict(PaymentError.PAYMENT_IN_PROGRESS);
        }
    }

    private static boolean mayTakeAnotherCard(PaymentInvoice i, Instant now) {
        return PaymentInvoice.FAILURE.equals(i.getStatus()) && i.getExpiresAt() != null
                && i.getExpiresAt().plus(SumChangeGuard.BANK_LAG).isAfter(now);
    }

    private static StartedPayment started(PaymentInvoice inv) {
        return new StartedPayment(inv.getExternalId(), inv.getPageUrl(), inv.getAmountMinor(), inv.getExpiresAt());
    }
}
