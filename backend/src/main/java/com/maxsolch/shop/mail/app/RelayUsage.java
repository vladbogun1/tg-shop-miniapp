package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * How much of a service's daily limit is used up, in its own words: Resend's answer to every letter names the number,
 * and it counts what we cannot see (letters of other programs on the account, incoming ones). A new day starts at
 * midnight UTC. Kept in the service part of the settings, as «2026-12-29 64».
 */
@Component
class RelayUsage {

    /** @param used letters of today out of {@code limit} */
    public record UsedToday(int used, int limit) {
    }

    /** Asked for at the call: a setting of the guest orders checks the mail, so the settings are built after it. */
    private final ObjectProvider<SettingsService> settings;
    private final Clock clock;

    RelayUsage(ObjectProvider<SettingsService> settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /** @param used null = not known */
    void note(Relay relay, Integer used) {
        String value = used == null ? "" : day() + " " + used;
        if (!value.equals(settings.getObject().system(setting(relay)).orElse(""))) {
            settings.getObject().putSystem(setting(relay), value);
        }
    }

    /** Null = not known. */
    UsedToday today(Relay relay) {
        String[] parts = settings.getObject().system(setting(relay)).orElse("").split(" ");
        if (parts.length != 2) {
            return null;
        }
        return new UsedToday(parts[0].equals(day().toString()) ? Integer.parseInt(parts[1]) : 0, relay.dailyLimit());
    }

    private static String setting(Relay relay) {
        return "mail." + relay.name().toLowerCase() + "UsedToday";
    }

    private LocalDate day() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }
}
