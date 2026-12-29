package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderOnlinePayments;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Refunds of online payments, asked of the cashier that took the money. The bank is never called inside a database
 * transaction.
 */
@Slf4j
@Service
public class OnlineRefunds {

    private final Cashiers cashiers;
    private final PaymentInvoiceRepository invoices;
    private final OnlinePaymentService payments;
    private final TransactionTemplate tx;
    private final DbLocks locks;
    private final Clock clock;

    public OnlineRefunds(Cashiers cashiers, PaymentInvoiceRepository invoices, OnlinePaymentService payments,
                         TransactionTemplate tx, DbLocks locks, Clock clock) {
        this.cashiers = cashiers;
        this.invoices = invoices;
        this.payments = payments;
        this.tx = tx;
        this.locks = locks;
        this.clock = clock;
    }

    /**
     * Admin refund of a paid invoice — {@code amountMinor} null = everything that is left. The
     * money is booked when monobank confirms it (status poll / webhook via {@link OnlinePaymentService#applyStatus}).
     */
    public void refund(byte[] orderId, String invoiceId, Long amountMinor) {
        String key = OrderOnlinePayments.RETURN_LOCK + UuidUtil.toString(orderId);
        try (DbLocks.Held ignored = locks.tryLock(key, OrderOnlinePayments.RETURN_LOCK_TTL)
                .orElseThrow(() -> new DomainException.BadRequest(PaymentError.REFUND_IN_PROGRESS))) {
            refundHeld(orderId, invoiceId, amountMinor);
        }
    }

    /**
     * {@link #refund} for a caller that holds the order's return lock. The remainder is read here, under that lock, so
     * two requests cannot both see the same one; the bank's request number is the same for the same refund, so a
     * repeated request is recognised by the bank instead of paying out twice.
     */
    public void refundHeld(byte[] orderId, String invoiceId, Long amountMinor) {
        PaymentInvoice inv = invoices.findByProviderAndExternalId(PaymentInvoice.PROVIDER_MONOBANK, invoiceId)
                .filter(i -> java.util.Arrays.equals(i.getOrderId(), orderId))
                .orElseThrow(() -> new DomainException.BadRequest(PaymentError.INVOICE_NOT_FOUND));
        if (inv.getAppliedAt() == null) {
            throw new DomainException.BadRequest(PaymentError.INVOICE_NOT_PAID);
        }
        long left = inv.getAmountMinor() - inv.getRefundedMinor();
        if (amountMinor != null && (amountMinor <= 0 || amountMinor > left)) {
            throw new DomainException.BadRequest(PaymentError.REFUND_AMOUNT_OUT_OF_RANGE, MoneyFormat.uah(left));
        }
        if (left <= 0) {
            throw new DomainException.BadRequest(PaymentError.ALREADY_REFUNDED);
        }
        if (inv.getRefundPendingUntil() != null && inv.getRefundPendingUntil().isAfter(clock.instant())) {
            // The bank has not confirmed the previous refund yet, so the remainder above is not final.
            throw new DomainException.BadRequest(PaymentError.MONO_REFUND_PENDING);
        }
        String extRef = inv.refundRequestRef(amountMinor == null ? left : amountMinor);
        try {
            boolean full = amountMinor == null || amountMinor == left;
            // A full refund of an untouched invoice returns the sold lines; anything else is one line.
            boolean asSold = full && inv.getRefundedMinor() == 0;
            cashiers.of(inv).api().cancel(inv.getExternalId(), extRef, full ? null : amountMinor,
                    refundItems(inv, full ? left : amountMinor, asSold));
        } catch (MonobankGateway.MonobankException e) {
            throw new DomainException.BadRequest(PaymentError.MONO_REFUND_REJECTED, e.getMessage());
        }
        tx.executeWithoutResult(s -> invoices.findForUpdate(PaymentInvoice.PROVIDER_MONOBANK, invoiceId)
                .ifPresent(i -> {
                    i.awaitRefundUntil(clock.instant().plus(Duration.ofDays(2)));
                    invoices.save(i);
                }));
        payments.refresh(inv);
    }

    /**
     * The paid invoice of the order that can take a refund of {@code amountMinor} (newest first),
     * for the return wizard; a 400 naming what is refundable when none can.
     */
    public String refundableInvoice(byte[] orderId, long amountMinor) {
        List<PaymentInvoice> all = invoices.findByOrderIdOrderByCreatedAtDesc(orderId);
        if (all.stream().anyMatch(i -> i.getRefundPendingUntil() != null && i.getRefundPendingUntil().isAfter(clock.instant()))) {
            // Not booked as refunded until the bank confirms: a second wizard now could return it twice.
            throw new DomainException.BadRequest(PaymentError.MONO_REFUND_PENDING);
        }
        List<PaymentInvoice> paid = all.stream()
                .filter(i -> i.getAppliedAt() != null)
                .toList();
        long most = paid.stream().mapToLong(i -> i.getAmountMinor() - i.getRefundedMinor()).max().orElse(0);
        return paid.stream()
                .filter(i -> i.getAmountMinor() - i.getRefundedMinor() >= amountMinor)
                .map(PaymentInvoice::getExternalId)
                .findFirst()
                .orElseThrow(() -> (most <= 0 ? new DomainException.BadRequest(PaymentError.MONO_NOTHING_TO_REFUND) : new DomainException.BadRequest(PaymentError.MONO_REFUND_LIMIT, MoneyFormat.uah(most))));
    }

    /**
     * Items of a refund, for the return receipt: a full refund returns exactly the lines sold; a
     * partial one is a single line for the amount.
     */
    List<MonobankGateway.BasketItem> refundItems(PaymentInvoice inv, long amount, boolean full) {
        if (full && inv.getBasketJson() != null) {
            try {
                List<MonobankGateway.BasketItem> sold = PaymentBasket.read(inv.getBasketJson());
                if (!sold.isEmpty()) {
                    return sold;
                }
            } catch (Exception e) {
                log.warn("invoice {}: unreadable basket_json — refunding as one line", inv.getExternalId());
            }
        }
        String shortId = UuidUtil.toString(inv.getOrderId()).substring(0, 8);
        return List.of(new MonobankGateway.BasketItem("Повернення за замовлення #" + shortId, 1, amount,
                "order-" + shortId, cashiers.of(inv).taxCodes()));
    }
}
