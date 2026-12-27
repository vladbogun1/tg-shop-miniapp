package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.MemoryRule.Chosen;
import com.maxsolch.shop.procurement.domain.evidence.MemoryRule.Observed;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryRuleTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    void twoOrdersAndOneMarkingMakeItSure() {
        assertThat(verified(List.of(seen(A, "1", false), seen(A, "2", true)), List.of(new Chosen(A, null)))).isTrue();
    }

    @Test
    void twoBoxesOfOneOrderAreOneObservation() {
        assertThat(verified(List.of(seen(A, "1", true), seen(A, "1", true)), List.of())).isFalse();
    }

    @Test
    void withoutAMarkingOnTheGoodsItIsOnlyAHint() {
        assertThat(verified(List.of(seen(A, "1", false), seen(A, "2", false)), List.of())).isFalse();
    }

    @Test
    void oneWordAgainstItIsEnough() {
        assertThat(verified(List.of(seen(A, "1", true), seen(B, "2", true)), List.of())).isFalse();
        assertThat(verified(List.of(seen(A, "1", true), seen(A, "2", true)), List.of(new Chosen(B, null)))).isFalse();
        assertThat(verified(List.of(seen(A, "1", true), seen(A, "2", true)), List.of(new Chosen(A, B)))).isFalse();
    }

    @Test
    void nothingReceivedIsNothingRemembered() {
        assertThat(MemoryRule.of(List.of(), List.of(new Chosen(A, null)))).isNull();
    }

    @Test
    void theWordsBelongToTheirSupplier() {
        assertThat(MemoryRule.hex(1L, "ZQ4  Pro", "Black")).isEqualTo(MemoryRule.hex(1L, "zq4 pro", "BLACK")).isNotEqualTo(MemoryRule.hex(2L, "ZQ4 Pro", "Black"));
        assertThat(MemoryRule.key(null, "ZQ4 Pro", "Black")).isNull();
        assertThat(MemoryRule.key(1L, null, null)).isNull();
    }

    private static boolean verified(List<Observed> observed, List<Chosen> chosen) {
        return MemoryRule.of(observed, chosen).verified();
    }

    private static Observed seen(UUID product, String order, boolean marked) {
        return new Observed(product, null, order, marked);
    }
}
