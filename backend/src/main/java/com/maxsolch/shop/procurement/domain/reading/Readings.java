package com.maxsolch.shop.procurement.domain.reading;

/**
 * The readings of a document ({@code supply_documents.readings}).
 *
 * @param current what the review stands on
 * @param next    a newer reading, running or waiting to be compared; it changes nothing until it is accepted
 */
public record Readings(int schemaVersion, ReadingRound current, ReadingRound next) {

    public static final Readings NONE = new Readings(1, null, null);

    /** The one that is running or was finished last. */
    public ReadingRound latest() {
        return next != null ? next : current;
    }

    /** The first reading is taken at once; a repeated one waits for a decision. */
    public Readings with(ReadingRound round) {
        return current == null || current.rev() == round.rev() ? new Readings(schemaVersion, round, next) : new Readings(schemaVersion, current, round);
    }

    public Readings accepted() {
        return next == null ? this : new Readings(schemaVersion, next, null);
    }

    public Readings refused() {
        return new Readings(schemaVersion, current, null);
    }
}
