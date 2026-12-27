package com.maxsolch.shop.catalog.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The receiving confirms the price a person saw: the version tells whether it was touched meanwhile, even there and back. */
class ProductPriceVersionTest {

    @Test
    void everyRealChangeIsCountedAndARepeatIsNot() {
        Product p = new Product();
        p.reprice(1_000);
        long first = p.getPriceVersion();

        p.reprice(1_000);
        assertThat(p.getPriceVersion()).isEqualTo(first);

        p.reprice(2_000);
        p.reprice(1_000);
        assertThat(p.getPriceVersion()).isEqualTo(first + 2);
    }
}
