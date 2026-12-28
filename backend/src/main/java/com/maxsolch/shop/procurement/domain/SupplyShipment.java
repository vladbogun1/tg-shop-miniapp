package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.PreorderBatch.EtaMode;

import java.time.LocalDate;

/**
 * How the goods travel. {@code eta}, {@code from} and {@code to} are what customers are told, the rest is for us.
 *
 * @param to of an approximate day — the day itself
 */
public record SupplyShipment(EtaMode eta, LocalDate from, LocalDate to, String carrier, String tracking, Way way) {

    public enum Way { SEA, AIR, RAIL, ROAD }

    public static final SupplyShipment NONE = new SupplyShipment(EtaMode.HIDDEN, null, null, null, null, null);

    private static final int TEXT_MAX = 120;

    /** Without the days the mode does not use; null — the days do not make a term. */
    public SupplyShipment tidy() {
        String by = text(carrier);
        String no = text(tracking);
        EtaMode mode = eta == null ? EtaMode.HIDDEN : eta;
        LocalDate day = to != null ? to : from;
        return switch (mode) {
            case HIDDEN -> new SupplyShipment(mode, null, null, by, no, way);
            case DATE -> from == null ? null : new SupplyShipment(mode, from, null, by, no, way);
            case RANGE -> from == null || to == null || to.isBefore(from) ? null : new SupplyShipment(mode, from, to, by, no, way);
            case APPROX -> day == null ? null : new SupplyShipment(mode, null, day, by, no, way);
        };
    }

    public boolean fits() {
        return length(carrier) <= TEXT_MAX && length(tracking) <= TEXT_MAX;
    }

    private static int length(String s) {
        return s == null ? 0 : s.strip().length();
    }

    private static String text(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
