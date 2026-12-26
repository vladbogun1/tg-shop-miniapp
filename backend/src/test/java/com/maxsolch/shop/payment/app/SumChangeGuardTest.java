package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.MonobankInvoiceStatus;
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
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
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
    private final Clock clock = mock(Clock.class);
    private final SumChangeGuard guard = new SumChangeGuard(locks, payments, invoices, mono, clock);
    private final byte[] id = new byte[16];

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(mono.isEnabled()).thenReturn(true);
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.of(held));
        when(change.get()).thenReturn("done");
    }

    @Test
    void thePageIsClosedBeforeTheChange_andTheLockIsHeldUntilItIsOver() {
        PaymentInvoice live = invoice("live", PaymentInvoice.CREATED);
        PaymentInvoice paidLongAgo = mock(PaymentInvoice.class);
        PaymentInvoice paidNow = invoice("paidNow", PaymentInvoice.SUCCESS);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(live, paidLongAgo, paidNow));

        assertThat(guard.change(id, change)).isEqualTo("done");

        InOrder in = inOrder(payments, mono, change, held);
        in.verify(mono).remove("live");
        in.verify(payments).applyStatus(argThat(s -> s.status().equals(PaymentInvoice.SUCCESS)));
        in.verify(held).extend(any());
        in.verify(change).get();
        in.verify(held).release();
        verify(mono, never()).remove("paidNow");
    }

    @Test
    void theBankDoesNotCloseThePage_theOrderKeepsItsSum() {
        PaymentInvoice open = invoice("open", PaymentInvoice.CREATED);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(open));
        doThrow(new MonobankGateway.MonobankException(400, "PAID", "already paid")).when(mono).remove("open");

        assertRefused();

        verify(held).release();
    }

    @Test
    void theBankDoesNotTellTheStatus_theOrderKeepsItsSum() {
        PaymentInvoice silent = invoice("silent", PaymentInvoice.CREATED);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(silent));
        when(mono.status("silent")).thenThrow(new MonobankGateway.MonobankException(0, "IO", "timeout"));

        assertRefused();
    }

    @Test
    void theBankAnswersTooSlowly_theChangeDoesNotRunOnAnExpiringLock() {
        PaymentInvoice slow = invoice("slow", PaymentInvoice.CREATED);
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(List.of(slow));
        when(clock.instant()).thenReturn(NOW, NOW, NOW.plusSeconds(61));

        assertRefused();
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

    /** Open in our database; {@code atBank} is what the bank answers about it. */
    private PaymentInvoice invoice(String externalId, String atBank) {
        PaymentInvoice i = mock(PaymentInvoice.class);
        when(i.getExternalId()).thenReturn(externalId);
        when(i.isOpen()).thenReturn(true);
        MonobankInvoiceStatus status = mock(MonobankInvoiceStatus.class);
        when(status.status()).thenReturn(atBank);
        when(mono.status(externalId)).thenReturn(status);
        return i;
    }
}
