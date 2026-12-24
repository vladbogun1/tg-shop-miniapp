package com.maxsolch.shop.promo.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** A review bonus grows when a photo is added: only an unused valid code, and never to something smaller. */
class PromoCodeGrowTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");

    private static PromoCode code(int percent, long max) {
        return PromoCode.personalOneTime("THANKS-ABCDEF", 1L, percent, 0, max, NOW.plus(Duration.ofDays(10)),
                PromoCode.SOURCE_REVIEW_BONUS, new byte[16]);
    }

    private static void check(PromoCode c, boolean grew, int percent, long max) {
        Instant expires = c.getExpiresAt();
        assertThat(c.growTo(5, 10_000, NOW)).isEqualTo(grew);
        assertThat(c.getDiscountPercent()).isEqualTo(percent);
        assertThat(c.getMaxDiscountMinor()).isEqualTo(max);
        assertThat(c.getExpiresAt()).isEqualTo(expires);
    }

    @Test
    void growsToTheBiggerSizeKeepingTheExpiry() {
        check(code(2, 4_000), true, 5, 10_000);
    }

    @Test
    void theSameOrABetterCodeIsLeftAlone() {
        check(code(5, 10_000), false, 5, 10_000);
        check(code(5, 0), false, 5, 0); // no ceiling is better than 100 UAH
        check(code(7, 20_000), false, 7, 20_000);
    }

    @Test
    void neverLosesWhatWasBetter() {
        check(code(2, 0), true, 5, 0);
        check(code(7, 4_000), true, 7, 10_000);
    }

    @Test
    void usedExpiredAndSwitchedOffCodesDoNotGrow() {
        PromoCode used = code(2, 4_000);
        used.countUse();
        check(used, false, 2, 4_000);
        PromoCode off = code(2, 4_000);
        off.deactivate();
        check(off, false, 2, 4_000);
        PromoCode expired = code(2, 4_000);
        expired.expireAt(NOW);
        check(expired, false, 2, 4_000);
    }
}
