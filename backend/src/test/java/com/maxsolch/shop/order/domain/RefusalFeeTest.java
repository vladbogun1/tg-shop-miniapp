package com.maxsolch.shop.order.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A refused parcel costs the customer at most 100 ₴, however the payment was changed on the way. */
class RefusalFeeTest {

    private static long kept(long prepayment, long refunded, long... payments) {
        Order o = new Order();
        OrderFixtures.set(o, "totalMinor", 260_000L);
        OrderFixtures.set(o, "prepaymentMinor", prepayment);
        OrderFixtures.set(o, "receivedMinor", Arrays.stream(payments).sum());
        OrderFixtures.set(o, "refundedMinor", refunded);
        List<OrderMoneyMovement> journal = Arrays.stream(payments).mapToObj(p -> OrderMoneyMovement.of(new byte[16],
                OrderMoneyMovement.Kind.PAYMENT, OrderMoneyMovement.Channel.MONO, p,
                OrderMoneyMovement.Source.AUTO, Instant.EPOCH, null, null, null)).toList();
        return RefusalFee.keptMinor(o, journal);
    }

    @Test
    void thePrepaymentStays() {
        assertThat(kept(10_000, 0, 10_000)).isEqualTo(10_000);
    }

    @Test
    void aBiggerPartPayment_onlyTheFeeStays() {
        assertThat(kept(60_000, 0, 10_000, 50_000)).isEqualTo(10_000);
        assertThat(kept(60_000, 0, 60_000)).isEqualTo(10_000);
    }

    @Test
    void switchedToFull_paidOrNot_onlyTheFeeStays() {
        assertThat(kept(0, 0, 10_000, 250_000)).isEqualTo(10_000);
        assertThat(kept(0, 0, 10_000)).isEqualTo(10_000);
    }

    @Test
    void paidInFullFromTheStart_nothingStays() {
        assertThat(kept(0, 0, 260_000)).isZero();
        assertThat(kept(0, 0, 200_000, 60_000)).isZero();
    }

    @Test
    void alreadyGivenBack_nothingStays() {
        assertThat(kept(10_000, 10_000, 10_000)).isZero();
        assertThat(kept(10_000, 4_000, 10_000)).isEqualTo(6_000);
    }
}
