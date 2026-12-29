package com.maxsolch.shop.procurement.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * What a supply waits for from people. One thing at a time, the first of the kinds: until it is done the next one is of no use.
 *
 * @param count   things put aside, or questions left in a draft
 * @param stamp   changes when it is a new task of the same kind: a postponed reminder comes back then
 * @param since   waits from
 * @param overdue it is time to worry
 */
public record SupplyTask(Kind kind, int count, String stamp, Instant since, boolean overdue) {

    /** The order is the order of importance. FREIGHT_BILL — about money. */
    public enum Kind { UNFINISHED_COUNT, PUT_ASIDE, CHECK, LATE, FREIGHT_BILL }

    /**
     * @param touched    the last change of anything in it
     * @param questions  left in a draft
     * @param counting   a box is open
     * @param aside      things of the received boxes nobody has decided about, {@code asideSince} — the first of those boxes
     * @param term       the last day customers were told; null — nothing was told
     * @param billOn     the day to ask for the bill of the delivery; null — no bill is waited for
     */
    public record Facts(Supply.Phase phase, int reviewRev, Instant touched, int questions, boolean counting, int aside, Instant asideSince,
                        LocalDate term, LocalDate billOn) {
    }

    /** A box is counted in one go; one left alone for so long was forgotten. */
    private static final Duration COUNT_PAUSE = Duration.ofHours(3);
    private static final Duration DAY = Duration.ofDays(1);
    private static final Duration DECIDE = Duration.ofDays(3);

    public static Optional<SupplyTask> of(Facts f, Instant now, java.time.ZoneId zone) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        Duration quiet = Duration.between(f.touched(), now);
        if (f.counting() && quiet.compareTo(COUNT_PAUSE) >= 0) {
            return Optional.of(new SupplyTask(Kind.UNFINISHED_COUNT, 0, "", f.touched(), quiet.compareTo(DAY) >= 0));
        }
        if (f.aside() > 0) {
            return Optional.of(new SupplyTask(Kind.PUT_ASIDE, f.aside(), String.valueOf(f.asideSince().toEpochMilli()), f.asideSince(),
                    Duration.between(f.asideSince(), now).compareTo(DECIDE) >= 0));
        }
        if (f.phase() == Supply.Phase.REVIEW) {
            return Optional.of(new SupplyTask(Kind.CHECK, f.questions(), String.valueOf(f.reviewRev()), f.touched(), quiet.compareTo(DAY) >= 0));
        }
        if (f.phase().expected() && f.term() != null && f.term().isBefore(today)) {
            return Optional.of(new SupplyTask(Kind.LATE, 0, f.term().toString(), f.term().plusDays(1).atStartOfDay(zone).toInstant(), true));
        }
        if (!f.phase().draft() && f.billOn() != null && !f.billOn().isAfter(today)) {
            return Optional.of(new SupplyTask(Kind.FREIGHT_BILL, 0, f.billOn().toString(), f.billOn().atStartOfDay(zone).toInstant(), false));
        }
        return Optional.empty();
    }
}
