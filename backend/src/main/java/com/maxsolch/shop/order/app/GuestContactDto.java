package com.maxsolch.shop.order.app;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.time.Instant;

/**
 * Where the letters of a guest order go and how the last one is doing.
 *
 * @param email          in full for the browser the order was placed in and for the admin, masked for anyone else
 * @param canChangeEmail this browser may correct the address now
 * @param letterStatus   the newest letter; null = none was written
 */
public record GuestContactDto(
        String email,
        boolean canChangeEmail,
        @Schema(allowableValues = {"PENDING", "SENT", "FAILED", "CANCELLED"}) @Nullable String letterStatus,
        @Nullable Instant letterAt) {
}
