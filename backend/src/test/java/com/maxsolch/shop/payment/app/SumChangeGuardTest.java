package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The sum of an order changes only after the page for the old sum is closed at the bank. */
@SuppressWarnings("unchecked")
class SumChangeGuardTest {

    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

    private final DbLocks locks = mock(DbLocks.class);
    private final DbLocks.Held held = mock(DbLocks.Held.class);
    private final OnlinePaymentService payments = mock(OnlinePaymentService.class);
    private final PaymentInvoiceRepository invoices = mock(PaymentInvoiceRepository.class);
    private final MonobankGateway mono = mock(MonobankGateway.class);
    private final Supplier<String> change = mock(Supplier.class);
    private final SumChangeGuard guard = new SumChangeGuard(locks, payments, invoices, mono, Clock.fixed(NOW, ZoneOffset.UTC));
    private final byte[] id = new byte[16];

    @BeforeEach
    void setUp() {
        when(mono.isEnabled()).thenReturn(true);
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.of(held));
        when(change.get()).thenReturn("done");
    }

    @Test
    void thePageIsClosedBeforeTheChange_andTheLockIsHeldUntilItIsOver() {
        PaymentInvoice open = invoice("open", PaymentInvoice.CREATED, 600);
        PaymentInvoice paid = invoice("paid", "success", 600);
        PaymentInvoice justExpired = invoice("justExpired", PaymentInvoice.CREATED, -1);
        PaymentInvoice expired = invoice("expired", PaymentInvoice.CREATED, -3600);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(open, paid, justExpired, expired));

        assertThat(guard.change(id, change)).isEqualTo("done");

        InOrder in = inOrder(payments, mono, change, held);
        in.verify(payments).refreshOrder(id);
        in.verify(mono).remove("open");
        in.verify(mono).remove("justExpired");
        in.verify(change).get();
        in.verify(held).release();
        verify(mono, never()).remove("paid");
        verify(mono, never()).remove("expired");
    }

    @Test
    void theBankDoesNotCloseThePage_theOrderKeepsItsSum() {
        PaymentInvoice open = invoice("open", PaymentInvoice.CREATED, 600);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(open));
        doThrow(new MonobankGateway.MonobankException(400, "PAID", "already paid")).when(mono).remove("open");

        assertRefused();

        verify(payments).refresh(open);
        verify(held).release();
    }

    @Test
    void aPaymentIsBeingStarted_theOrderKeepsItsSum() {
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.empty());

        assertRefused();
    }

    @Test
    void theLockIsNotReleased_theSavedChangeIsNotReportedAsFailed() {
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of());
        doThrow(new IllegalStateException("db")).when(held).release();

        assertThat(guard.change(id, change)).isEqualTo("done");
    }

    @Test
    void monobankIsOff_theChangeJustRuns() {
        when(mono.isEnabled()).thenReturn(false);

        assertThat(guard.change(id, change)).isEqualTo("done");
        verifyNoInteractions(locks, payments, invoices);
    }

    private void assertRefused() {
        assertThatThrownBy(() -> guard.change(id, change)).isInstanceOfSatisfying(DomainException.Conflict.class,
                e -> assertThat(e.getCode()).isEqualTo(PaymentError.INVOICE_NOT_CLOSED.code()));
        verify(change, never()).get();
    }

    private static PaymentInvoice invoice(String externalId, String status, long expiresInSeconds) {
        PaymentInvoice i = mock(PaymentInvoice.class);
        when(i.getExternalId()).thenReturn(externalId);
        when(i.getStatus()).thenReturn(status);
        when(i.getExpiresAt()).thenReturn(NOW.plusSeconds(expiresInSeconds));
        return i;
    }
}
