package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.MonobankInvoiceStatus;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The sum of an order changes only when no page of the bank can take the old one any more. */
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
    private final SumChangeGuard guard = new SumChangeGuard(locks, payments, invoices, OneCashier.of(mono), clock);
    private final byte[] id = new byte[16];
    private final List<PaymentInvoice> ofOrder = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(mono.isEnabled()).thenReturn(true);
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.of(held));
        when(held.extend(any())).thenReturn(true);
        when(change.get()).thenReturn("done");
        when(invoices.findByOrderIdOrderByCreatedAtDesc(id)).thenReturn(ofOrder);
        // The applier records what the bank says.
        when(payments.applyStatus(any())).thenAnswer(inv -> {
            MonobankInvoiceStatus s = inv.getArgument(0);
            ofOrder.stream().filter(i -> i.getExternalId().equals(s.invoiceId())).forEach(i -> i.moveTo(s.status()));
            return true;
        });
    }

    @Test
    void aLivePageIsClosedBeforeTheChange_andTheLockIsKeptUntilItIsOver() {
        page("live", PaymentInvoice.CREATED, 30);
        bank("live", PaymentInvoice.CREATED, PaymentInvoice.EXPIRED);

        assertThat(guard.change(id, change)).isEqualTo("done");

        InOrder in = inOrder(mono, held, change);
        in.verify(mono).remove("live");
        in.verify(held).extend(any());
        in.verify(change).get();
        in.verify(held).release();
    }

    @Test
    void anExpiredPageThatWasPaid_isCreditedAndNotClosed() {
        page("paid", PaymentInvoice.CREATED, -60);
        bank("paid", PaymentInvoice.SUCCESS);

        assertThat(guard.change(id, change)).isEqualTo("done");
        verify(payments).applyStatus(any());
        verify(mono, never()).remove(any());
    }

    @Test
    void aFailedPageStillTakesMoney_untilItExpires() {
        page("failed", PaymentInvoice.FAILURE, 30);
        page("failedLongAgo", PaymentInvoice.FAILURE, -60);
        bank("failed", PaymentInvoice.FAILURE, PaymentInvoice.EXPIRED);
        bank("failedLongAgo", PaymentInvoice.FAILURE);

        assertThat(guard.change(id, change)).isEqualTo("done");
        verify(mono).remove("failed");
        verify(mono, never()).remove("failedLongAgo");
    }

    @Test
    void theBankIsTakingMoneyNow() {
        page("busy", PaymentInvoice.CREATED, 30);
        bank("busy", PaymentInvoice.PROCESSING);

        assertRefused(PaymentError.PAYMENT_IN_PROGRESS);
    }

    @Test
    void theBankDoesNotCloseThePage() {
        page("open", PaymentInvoice.CREATED, 30);
        bank("open", PaymentInvoice.CREATED);
        doThrow(new MonobankGateway.MonobankException(400, "PAID", "already paid")).when(mono).remove("open");

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
        verify(held).release();
    }

    @Test
    void theBankSaysClosed_butThePageIsStillOpen() {
        page("open", PaymentInvoice.CREATED, 30);
        bank("open", PaymentInvoice.CREATED);

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void theStatusIsLostAfterTheClosing() {
        page("open", PaymentInvoice.CREATED, 30);
        bank("open", PaymentInvoice.CREATED);
        doAnswer(inv -> {
            when(mono.status("open")).thenThrow(new MonobankGateway.MonobankException(0, "IO", "timeout"));
            return null;
        }).when(mono).remove("open");

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void anEmptyAnswerIsNoAnswer() {
        page("open", PaymentInvoice.CREATED, 30);
        when(mono.status("open")).thenReturn(status(null, null));

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void anUnknownStatusIsNoAnswer_theSecondTimeToo() {
        page("open", PaymentInvoice.CREATED, 30);
        bank("open", "something-new");

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void aStatusWeDidNotRecord_otherSumOrCurrency() {
        page("open", PaymentInvoice.CREATED, 30);
        bank("open", PaymentInvoice.SUCCESS);
        doReturn(true).when(payments).applyStatus(any());

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void theBankAnswersTooSlowly_theChangeDoesNotRunOnAnExpiringLock() {
        page("slow", PaymentInvoice.CREATED, 30);
        when(mono.status("slow")).thenAnswer(inv -> {
            when(clock.instant()).thenReturn(NOW.plusSeconds(61));
            return status("slow", PaymentInvoice.EXPIRED);
        });

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void theLockIsLost() {
        when(held.extend(any())).thenReturn(false);

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void aPaymentIsBeingStarted() {
        when(locks.lockWaiting(any(), any(), any())).thenReturn(Optional.empty());

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void theLockIsNotReleased_theSavedChangeIsNotReportedAsFailed() {
        doThrow(new IllegalStateException("db")).when(held).release();

        assertThat(guard.change(id, change)).isEqualTo("done");
    }

    @Test
    void monobankIsOff_theChangeJustRuns() {
        when(mono.isEnabled()).thenReturn(false);
        page("over", PaymentInvoice.EXPIRED, -60);

        assertThat(guard.change(id, change)).isEqualTo("done");
        verifyNoInteractions(locks);
    }

    @Test
    void monobankWasSwitchedOff_aPageOpenedBeforeMayStillTakeMoney() {
        when(mono.isEnabled()).thenReturn(false);
        page("open", PaymentInvoice.CREATED, 30);

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void anAnswerWithoutTheInvoiceIsNoAnswer_evenWhenTheStatusIsTheOneWeHave() {
        page("failed", PaymentInvoice.FAILURE, -60);
        when(mono.status("failed")).thenReturn(status(null, PaymentInvoice.FAILURE));

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    @Test
    void anAnswerWeCouldNotApplyIsNoAnswer() {
        page("failed", PaymentInvoice.FAILURE, -60);
        bank("failed", PaymentInvoice.FAILURE);
        doReturn(false).when(payments).applyStatus(any());

        assertRefused(PaymentError.INVOICE_NOT_CLOSED);
    }

    private void assertRefused(PaymentError why) {
        assertThatThrownBy(() -> guard.change(id, change)).isInstanceOfSatisfying(DomainException.Conflict.class,
                e -> assertThat(e.getCode()).isEqualTo(why.code()));
        verify(change, never()).get();
    }

    /** A page as our database knows it. */
    private void page(String externalId, String status, long expiresInMinutes) {
        PaymentInvoice i = PaymentInvoice.open(id, null, externalId, 1000_00, "url", "page", null,
                NOW.plus(Duration.ofMinutes(expiresInMinutes)));
        ReflectionTestUtils.setField(i, "id", UuidUtil.randomBytes());
        i.moveTo(status);
        ofOrder.add(i);
        when(invoices.findById(i.getId())).thenReturn(Optional.of(i));
    }

    /** What the bank answers, call after call (the last answer repeats). */
    private void bank(String externalId, String... statuses) {
        var stub = when(mono.status(externalId));
        for (String s : statuses) {
            stub = stub.thenReturn(status(externalId, s));
        }
    }

    private static MonobankInvoiceStatus status(String externalId, String status) {
        return new MonobankInvoiceStatus(externalId, status, null, null, null, null, null, null, null, null, null, null);
    }
}
