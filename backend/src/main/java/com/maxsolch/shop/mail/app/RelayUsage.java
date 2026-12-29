package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.infra.RelayClient.Answer;
import com.maxsolch.shop.mail.infra.RelayClient.Outcome;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * How much of a service's daily limit is used up. Resend says it itself in the answer to every letter, and it counts
 * what we cannot see (letters of other programs on the account, incoming ones); for Brevo the shop counts the letters
 * it took. A new day starts at midnight UTC. Kept in the service part of the settings, as «2026-12-29 64».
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

    void note(Relay relay, Answer answer) {
        boolean taken = answer.outcome() == Outcome.TAKEN;
        if (!relay.tellsUsage()) {
            if (taken) {
                UsedToday before = today(relay);
                set(relay, before == null ? 1 : before.used() + 1);
            }
        } else if (answer.usedToday() != null || taken) {
            // A refusal without the number says nothing about it; a taken letter without it means there is no daily limit
            set(relay, answer.usedToday());
        }
    }

    /**
     * The day's letters are over by our own count. Brevo does not document what it does with a letter above the limit,
     * and one it would hold until tomorrow is worse than one from the mailbox.
     */
    boolean spent(Relay relay) {
        UsedToday today = relay.tellsUsage() ? null : today(relay);
        return today != null && today.used() >= today.limit();
    }

    /** @param used null = not known */
    private void set(Relay relay, Integer used) {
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
