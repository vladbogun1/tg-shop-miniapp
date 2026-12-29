package com.maxsolch.shop.procurement.app;

import java.time.LocalDate;

/** What the storefront is told of a batch on its way. */
public final class BatchDtos {

    private BatchDtos() {
    }

    /**
     * When goods are expected, as the customer sees it. {@code stage}: {@code ordered} | {@code in_transit};
     * {@code mode} DATE / RANGE / APPROX / HIDDEN; {@code approxWeeks} only for APPROX (0 = «найближчим часом»).
     */
    public record EtaDto(String stage, String mode, LocalDate from, LocalDate to, Integer approxWeeks, String note) {
    }
}
