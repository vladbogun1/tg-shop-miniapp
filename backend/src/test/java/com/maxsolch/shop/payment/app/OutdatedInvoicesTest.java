package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.jobs.DbLocks;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** After the sum of an order changed, only the payment pages for the old sum are closed. */
class OutdatedInvoicesTest {

    private final DbLocks locks = mock(DbLocks.class);
    private final OnlinePaymentService payments = mock(OnlinePaymentService.class);
    private final PaymentInvoiceRepository invoices = mock(PaymentInvoiceRepository.class);
    private final MonobankGateway mono = mock(MonobankGateway.class);
    private final OutdatedInvoices outdated = new OutdatedInvoices(locks, payments, invoices, mono);
    private final byte[] id = new byte[16];

    @Test
    void closesOpenPagesOfAnotherAmount_underTheLockOfPaymentStarts() {
        PaymentInvoice old = invoice(PaymentInvoice.CREATED, 100_000);
        PaymentInvoice current = invoice(PaymentInvoice.CREATED, 70_000);
        PaymentInvoice paid = invoice("success", 100_000);
        when(mono.isEnabled()).thenReturn(true);
        DbLocks.Held held = mock(DbLocks.Held.class);
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.of(held));
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(old, current, paid));

        outdated.close(id, 70_000);

        verify(payments).removeQuietly(old);
        verify(payments, never()).removeQuietly(current);
        verify(payments, never()).removeQuietly(paid);
        verify(held).release();
    }

    @Test
    void theLockIsBusy_thePagesAreClosedAnyway() {
        PaymentInvoice old = invoice(PaymentInvoice.CREATED, 100_000);
        when(mono.isEnabled()).thenReturn(true);
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.empty());
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(old));

        outdated.close(id, 0);

        verify(payments).removeQuietly(old);
    }

    @Test
    void monobankIsOff_nothingToDo() {
        outdated.close(id, 0);

        verifyNoInteractions(locks, payments, invoices);
    }

    private static PaymentInvoice invoice(String status, long amount) {
        PaymentInvoice i = mock(PaymentInvoice.class);
        when(i.getStatus()).thenReturn(status);
        when(i.getAmountMinor()).thenReturn(amount);
        return i;
    }
}
