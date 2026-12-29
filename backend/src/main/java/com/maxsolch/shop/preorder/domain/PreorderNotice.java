package com.maxsolch.shop.preorder.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * The facts a bot message of the queue was put in the outbox for. They are compared with the place when the message
 * goes out: a hold that has ended or was bought is not announced any more.
 *
 * @param holdUntil when the announced hold ends
 * @param position  the place in line of somebody who did not get a unit
 * @param reason    why the place was closed
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PreorderNotice(int schemaVersion, long place, Instant holdUntil, Integer position, String reason) {

    public enum Kind {
        SUBSCRIBED, HOLD, ARRIVED, HOLD_ENDING, HOLD_EXPIRED, STILL_WAITING, CLOSED, BATCH_CANCELLED;

        private static final String PREFIX = "PREORDER_";

        /** The kind as the outbox and the «Бот и сайт» journal know it. */
        public String code() {
            return PREFIX + name();
        }

        public static boolean known(String code) {
            return code.startsWith(PREFIX);
        }

        public static Kind of(String code) {
            return valueOf(code.substring(PREFIX.length()));
        }
    }

    public static PreorderNotice of(long place) {
        return new PreorderNotice(1, place, null, null, null);
    }

    public PreorderNotice until(Instant end) {
        return new PreorderNotice(schemaVersion, place, end, position, reason);
    }

    public PreorderNotice at(int newPosition) {
        return new PreorderNotice(schemaVersion, place, holdUntil, newPosition, reason);
    }

    public PreorderNotice because(String why) {
        return new PreorderNotice(schemaVersion, place, holdUntil, position, why);
    }
}
