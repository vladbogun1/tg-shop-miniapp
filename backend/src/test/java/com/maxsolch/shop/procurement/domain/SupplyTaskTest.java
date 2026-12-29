package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.Supply.Phase;
import com.maxsolch.shop.procurement.domain.SupplyTask.Facts;
import com.maxsolch.shop.procurement.domain.SupplyTask.Kind;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SupplyTaskTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    private static Facts facts(Phase phase, Duration quiet, boolean counting, int aside, LocalDate term, LocalDate bill) {
        return new Facts(phase, 2, NOW.minus(quiet), 3, counting, aside, aside == 0 ? null : NOW.minus(Duration.ofDays(4)), term, bill);
    }

    private static Optional<Kind> kind(Facts f) {
        return SupplyTask.of(f, NOW, ZoneId.of("Europe/Kyiv")).map(SupplyTask::kind);
    }

    @Test
    void nothingToDoIsNoRow() {
        assertThat(kind(facts(Phase.FIXED, Duration.ofDays(30), false, 0, TODAY, null))).isEmpty();
        assertThat(kind(facts(Phase.FIXED, Duration.ZERO, false, 0, null, TODAY.plusDays(1)))).isEmpty();
        assertThat(kind(facts(Phase.RECEIVED, Duration.ZERO, false, 0, TODAY.minusDays(9), null))).isEmpty();
        assertThat(kind(facts(Phase.READING, Duration.ofDays(2), false, 0, null, TODAY))).isEmpty();
    }

    @Test
    void theFirstThingToDoIsTheOnlyOne() {
        LocalDate past = TODAY.minusDays(1);
        assertThat(kind(facts(Phase.PARTIAL, Duration.ofHours(3), true, 1, past, past))).contains(Kind.UNFINISHED_COUNT);
        assertThat(kind(facts(Phase.PARTIAL, Duration.ofHours(1), true, 1, past, past))).contains(Kind.PUT_ASIDE);
        assertThat(kind(facts(Phase.PARTIAL, Duration.ZERO, false, 0, past, past))).contains(Kind.LATE);
        assertThat(kind(facts(Phase.RECEIVED, Duration.ZERO, false, 0, past, TODAY))).contains(Kind.FREIGHT_BILL);
    }

    @Test
    void aDraftIsOverdueWhenNobodyTouchesItForADay() {
        SupplyTask fresh = SupplyTask.of(facts(Phase.REVIEW, Duration.ofHours(23), false, 0, null, null), NOW, ZoneId.of("Europe/Kyiv")).orElseThrow();
        SupplyTask old = SupplyTask.of(facts(Phase.REVIEW, Duration.ofHours(24), false, 0, null, null), NOW, ZoneId.of("Europe/Kyiv")).orElseThrow();

        assertThat(fresh.overdue()).isFalse();
        assertThat(old.overdue()).isTrue();
        assertThat(old.count()).isEqualTo(3);
        assertThat(old.stamp()).as("a correction does not bring a postponed row back").isEqualTo(fresh.stamp());
    }
}
