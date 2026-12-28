package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderMoneyMovement.Channel;
import com.maxsolch.shop.order.domain.OrderMoneyMovement.Kind;
import com.maxsolch.shop.order.domain.OrderMoneyMovement.Source;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which line of the money journal is "the customer has bought". */
class AdPurchasesTest {

    private static final Instant T = Instant.parse("2026-12-27T10:00:00Z");

    @Test
    void theEarliestRealMoneyCounts() {
        assertThat(AdPurchases.firstPayment(List.of())).isEmpty();
        assertThat(AdPurchases.firstPayment(List.of(
                line(Kind.PAYMENT, Channel.CASH, 90_000, 60),
                line(Kind.PAYMENT, Channel.MONO, 10_000, 5)))).contains(T.plusSeconds(5));
        assertThat(AdPurchases.firstPayment(List.of(line(Kind.PAYMENT, Channel.NP_COD, 90_000, 7)))).contains(T.plusSeconds(7));
    }

    @Test
    void refundsClaimsAndMovedMoneyDoNot() {
        assertThat(AdPurchases.firstPayment(List.of(
                line(Kind.REFUND, Channel.MONO, 10_000, 1),
                line(Kind.PAYMENT, Channel.EXCHANGE, 10_000, 1),
                line(Kind.PAYMENT, Channel.NP_CLAIM, 10_000, 1)))).isEmpty();
        assertThat(AdPurchases.firstPayment(List.of(
                line(Kind.PAYMENT, Channel.MERGE, 10_000, 1),
                line(Kind.PAYMENT, Channel.MONO, 10_000, 2)))).isEmpty();
    }

    private static OrderMoneyMovement line(Kind kind, Channel channel, long minor, int second) {
        return OrderMoneyMovement.of(new byte[16], kind, channel, minor, Source.AUTO, T.plusSeconds(second), null, null, null);
    }
}
