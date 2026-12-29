package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * How much of Resend's daily limit is used up, in Resend's own words: its answer to every letter names the number, and
 * it counts what we cannot see (letters of other programs on the account, incoming ones). A new day starts at midnight
 * UTC. Kept in the service part of the settings, as «2026-12-29 64».
 */
@Component
class ResendUsage {

    /** @param used letters of today out of {@code limit} */
    public record UsedToday(int used, int limit) {
    }

    /** The free plan. A paid one has no daily limit and sends no number. */
    private static final int LIMIT = 100;
    private static final String SETTING = "mail.resendUsedToday";

    /** Asked for at the call: a setting of the guest orders checks the mail, so the settings are built after it. */
    private final ObjectProvider<SettingsService> settings;
    private final Clock clock;

    ResendUsage(ObjectProvider<SettingsService> settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /** @param used null = not known */
    void note(Integer used) {
        String value = used == null ? "" : day() + " " + used;
        if (!value.equals(settings.getObject().system(SETTING).orElse(""))) {
            settings.getObject().putSystem(SETTING, value);
        }
    }

    /** Null = not known. */
    UsedToday today() {
        String[] parts = settings.getObject().system(SETTING).orElse("").split(" ");
        if (parts.length != 2) {
            return null;
        }
        return new UsedToday(parts[0].equals(day().toString()) ? Integer.parseInt(parts[1]) : 0, LIMIT);
    }

    private LocalDate day() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }
}
