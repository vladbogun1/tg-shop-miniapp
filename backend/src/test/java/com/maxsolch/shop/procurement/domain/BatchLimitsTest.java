package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The money the admin types is bounded: one typo must not turn the cost of goods into trillions. */
class BatchLimitsTest {

    private static void rejects(Runnable call, ProcurementError code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(DomainException.BadRequest.class, e -> assertThat(e.errorCode()).isEqualTo(code));
    }

    @Test
    void anExpenseIsNotZeroAndBoundedBothWays() {
        rejects(() -> BatchLimits.expense(99_999_999_999_999L), ProcurementError.AMOUNT_TOO_BIG);
        rejects(() -> BatchLimits.expense(-10_000_000_001L), ProcurementError.AMOUNT_TOO_BIG);
        rejects(() -> BatchLimits.expense(0L), ProcurementError.BAD_AMOUNT);
        rejects(() -> BatchLimits.expense(null), ProcurementError.BAD_AMOUNT);
        assertThat(BatchLimits.expense(-10_000_000_000L)).isEqualTo(-10_000_000_000L);
    }

    @Test
    void theRateIsAboveZeroAndNotAbove10000() {
        rejects(() -> BatchLimits.rate(new BigDecimal("10000.01")), ProcurementError.BAD_RATE);
        rejects(() -> BatchLimits.rate(BigDecimal.ZERO), ProcurementError.BAD_RATE);
        assertThat(BatchLimits.rate(new BigDecimal("10000"))).isEqualByComparingTo("10000");
    }

    @Test
    void aPurchasePriceMayBeUnknownButNotNegativeOrAbsurd() {
        rejects(() -> BatchLimits.unitPrice(10_000_000_001L), ProcurementError.PRICE_TOO_BIG);
        rejects(() -> BatchLimits.unitPrice(-1L), ProcurementError.BAD_PRICE);
        assertThat(BatchLimits.unitPrice(null)).isNull();
        assertThat(BatchLimits.unitPrice(10_000_000_000L)).isEqualTo(10_000_000_000L);
    }
}
