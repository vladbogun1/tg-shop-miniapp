package com.maxsolch.shop.whatsnew.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseVersionTest {

    private static long order(String tag) {
        return ReleaseVersion.parse(tag).orElseThrow().order();
    }

    @Test
    void comparesNumbersNotText() {
        assertThat(order("v3.9.0")).isLessThan(order("v3.10.0"));
        assertThat(order("v3.86.3")).isLessThan(order("v3.87.0"));
        assertThat(order("v3.999.9999")).isLessThan(order("v4.0.0"));
    }

    @Test
    void preReleaseCountsAsItsRelease() {
        assertThat(ReleaseVersion.parse("3.87.0-rc1")).get().hasToString("v3.87.0");
    }

    @Test
    void whatIsNotAReleaseTagIsEmpty() {
        assertThat(ReleaseVersion.parse("latest")).isEmpty();
        assertThat(ReleaseVersion.parse("v3.87")).isEmpty();
        assertThat(ReleaseVersion.parse("v3.87.0; drop")).isEmpty();
        assertThat(ReleaseVersion.parse(null)).isEmpty();
    }
}
