package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** «Отложить»: which orders may wait for the money, and until when they look postponed. */
class PaymentPostponementTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final Order order = new Order();

    @BeforeEach
    void waitingForAPrepayment() {
        OrderFixtures.set(order, "status", OrderStatus.NEW);
        OrderFixtures.set(order, "totalMinor", 345_000L);
        OrderFixtures.set(order, "prepaymentMinor", 10_000L);
        OrderFixtures.set(order, "paymentDueAt", NOW.plusSeconds(60));
    }

    @Test
    void countsFromNow_andMarksTheOrder() {
        assertThat(PaymentPostponement.active(order)).isFalse();

        PaymentPostponement.postpone(order, 3, NOW);

        assertThat(order.getPaymentDueAt()).isEqualTo(NOW.plus(Duration.ofDays(3)));
        assertThat(PaymentPostponement.active(order)).isTrue();
    }

    @Test
    void paidOrApproved_isAnOrdinaryOrderAgain() {
        PaymentPostponement.postpone(order, 3, NOW);
        OrderFixtures.set(order, "receivedMinor", 10_000L);
        assertThat(PaymentPostponement.active(order)).isFalse();

        OrderFixtures.set(order, "receivedMinor", 0L);
        OrderFixtures.set(order, "status", OrderStatus.APPROVED);
        assertThat(PaymentPostponement.active(order)).isFalse();
    }

    @Test
    void paidThenDearer_isNotPostponedAgain() {
        PaymentPostponement.postpone(order, 3, NOW);
        OrderFixtures.set(order, "paid", true);
        OrderFixtures.set(order, "prepaymentMinor", 0L);
        OrderFixtures.set(order, "receivedMinor", 345_000L);
        OrderFixtures.set(order, "totalMinor", 400_000L); // an item added after the payment
        assertThat(PaymentPostponement.active(order)).isFalse();
        assertThatThrownBy(() -> PaymentPostponement.postpone(order, 7, NOW)).isInstanceOf(DomainException.BadRequest.class);
    }

    @Test
    void refusedWhenNothingIsAwaited() {
        OrderFixtures.set(order, "receivedMinor", 10_000L);
        refused();
        OrderFixtures.set(order, "receivedMinor", 0L);
        OrderFixtures.set(order, "paymentDueAt", null);
        refused();
        OrderFixtures.set(order, "paymentDueAt", NOW);
        OrderFixtures.set(order, "status", OrderStatus.REJECTED);
        refused();
    }

    private void refused() {
        assertThatThrownBy(() -> PaymentPostponement.postpone(order, 1, NOW)).isInstanceOf(DomainException.BadRequest.class);
        assertThat(order.getPaymentPostponedAt()).isNull();
    }
}
