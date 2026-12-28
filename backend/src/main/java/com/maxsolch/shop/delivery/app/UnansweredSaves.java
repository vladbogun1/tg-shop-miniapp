package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Waybills NP may have made without us knowing ({@code system.np.uncertain.<orderId>}): when the save was sent and to
 * which cabinet — the waybill is looked for there even after new ones go through another.
 */
@Component
class UnansweredSaves {

    static final String PREFIX = "np.uncertain.";
    /** NP itself forgets a waybill nobody handed over; an older mark says nothing any more. */
    static final Duration KEEP = Duration.ofDays(60);

    private final SettingsService settings;
    private final Clock clock;

    UnansweredSaves(SettingsService settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    record Mark(Instant at, String accountId) {
    }

    Mark put(String orderId, String accountId) {
        settings.putSystem(PREFIX + orderId, clock.millis() + ":" + accountId);
        return new Mark(clock.instant(), accountId);
    }

    void clear(String orderId) {
        settings.putSystem(PREFIX + orderId, "");
    }

    Optional<Mark> of(String orderId) {
        return settings.system(PREFIX + orderId).flatMap(this::read);
    }

    boolean anyIn(String accountId) {
        return settings.systemByPrefix(PREFIX).values().stream().map(this::read).flatMap(Optional::stream)
                .anyMatch(m -> m.accountId().equals(accountId));
    }

    /** {@code <millis>:<account>}; without the account — written before V113, the first cabinet's. */
    private Optional<Mark> read(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String[] parts = raw.trim().split(":", 2);
        Instant at = Instant.ofEpochMilli(Long.parseLong(parts[0]));
        String account = parts.length > 1 ? parts[1] : UuidUtil.toString(NpAccount.firstId());
        return at.isBefore(clock.instant().minus(KEEP)) ? Optional.empty() : Optional.of(new Mark(at, account));
    }
}
