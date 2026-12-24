package com.maxsolch.shop.review.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BonusLadderTest {

    @ParameterizedTest
    @CsvSource({"0, 10000", "1, 10000", "2, 15000", "3, 20000", "4, 20000", "10, 20000"})
    void eachFurtherProductWithAPhotoRaisesTheCeilingUpToTheTop(long photoReviews, long expected) {
        assertThat(new BonusLadder(10_000, 5_000, 20_000).ceiling(photoReviews)).isEqualTo(expected);
    }

    @Test
    void aTopBelowTheBaseOrNoStepLeavesTheBase() {
        assertThat(new BonusLadder(10_000, 5_000, 0).ceiling(3)).isEqualTo(10_000);
        assertThat(new BonusLadder(10_000, 0, 20_000).ceiling(3)).isEqualTo(10_000);
    }

    @Test
    void aBonusWithoutACeilingStaysWithoutOne() {
        assertThat(new BonusLadder(0, 5_000, 20_000).ceiling(3)).isZero();
    }
}
