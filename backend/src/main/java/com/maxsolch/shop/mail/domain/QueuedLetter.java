package com.maxsolch.shop.mail.domain;

import java.time.Duration;
import java.util.List;

/**
 * A letter waiting in the queue.
 *
 * @param refId    what the letter is about (an order), null = nothing
 * @param attempts how many times it has been tried
 */
public record QueuedLetter(long id, String kind, byte[] refId, Letter letter, int attempts) {

    private static final List<Duration> PAUSES = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(6));

    /** This attempt is the last one: nobody waits for an order letter longer than that. */
    public boolean lastAttempt() {
        return attempts >= PAUSES.size();
    }

    /** The pause before the next attempt; not for the {@link #lastAttempt last} one. */
    public Duration pause() {
        return PAUSES.get(attempts);
    }
}
