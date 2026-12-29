package com.maxsolch.shop.seller.domain;

import com.maxsolch.shop.seller.domain.SellerPick.Candidate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SellerPickTest {

    @Test
    void equalSharesFillUpEvenly() {
        long[] taken = {0, 0};
        for (int i = 0; i < 100; i++) {
            long order = 300_00 + i * 37_00L;
            String to = SellerPick.of(List.of(new Candidate("a", 50, taken[0], null), new Candidate("b", 50, taken[1], null)),
                    order).orElseThrow();
            taken[to.equals("a") ? 0 : 1] += order;
        }
        assertThat(Math.abs(taken[0] - taken[1])).isLessThan(5000_00);
    }

    @Test
    void theShareIsKept() {
        long[] taken = {0, 0};
        for (int i = 0; i < 400; i++) {
            String to = SellerPick.of(List.of(new Candidate("a", 75, taken[0], null), new Candidate("b", 25, taken[1], null)),
                    1000_00).orElseThrow();
            taken[to.equals("a") ? 0 : 1] += 1000_00;
        }
        assertThat(taken[0]).isBetween(299 * 1000_00L, 301 * 1000_00L);
    }

    @Test
    void anOrderAboveTheLimitGoesToTheOther() {
        List<Candidate> two = List.of(new Candidate("a", 50, 0, 999_99L), new Candidate("b", 50, 900_000_00, 1000_00L));
        assertThat(SellerPick.of(two, 1000_00)).contains("b");
        assertThat(SellerPick.of(two, 999_99)).contains("a");
        assertThat(SellerPick.of(two, 1000_01)).isEmpty();
    }

    @Test
    void withoutAShareNothingIsGiven() {
        assertThat(SellerPick.of(List.of(new Candidate("a", 0, 0, null)), 1)).isEmpty();
        assertThat(SellerPick.of(List.of(), 1)).isEmpty();
    }
}
