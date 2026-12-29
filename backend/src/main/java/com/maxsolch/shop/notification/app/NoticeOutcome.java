package com.maxsolch.shop.notification.app;

import org.apache.http.conn.ConnectTimeoutException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiValidationException;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;

/**
 * How one attempt to message a customer ended. The point is telling «it surely did not go out» (may be repeated) from
 * «nobody knows» (a lost answer: a repeat could show the customer the same message twice).
 *
 * @param pause how long Telegram asked to wait, null when it did not
 */
public record NoticeOutcome(Outcome outcome, Duration pause, String error) {

    public enum Outcome {
        SENT,
        /** There was nothing to say, or nobody to say it to. */
        NOTHING,
        /** Telegram answered «no» and will answer so again: the bot is blocked, the text is malformed. */
        REFUSED,
        /** Surely not delivered; worth another try. */
        NOT_SENT,
        /** The answer was lost: it may have been delivered. */
        UNKNOWN
    }

    /** The connection was never made, so no request has reached Telegram. */
    private static final List<Class<? extends Throwable>> NEVER_LEFT = List.of(ConnectException.class,
            ConnectTimeoutException.class, UnknownHostException.class, NoRouteToHostException.class);

    static final NoticeOutcome SENT = new NoticeOutcome(Outcome.SENT, null, null);
    static final NoticeOutcome NOTHING = new NoticeOutcome(Outcome.NOTHING, null, null);

    /** The failure of the call itself; {@code error} is the readable reason without secrets. */
    static NoticeOutcome failed(Throwable t, String error) {
        if (t instanceof TelegramApiValidationException) {
            return new NoticeOutcome(Outcome.REFUSED, null, error);
        }
        if (t instanceof TelegramApiRequestException r && r.getErrorCode() != null && r.getErrorCode() < 500) {
            if (r.getErrorCode() != 429) {
                return new NoticeOutcome(Outcome.REFUSED, null, error);
            }
            Integer after = r.getParameters() == null ? null : r.getParameters().getRetryAfter();
            return new NoticeOutcome(Outcome.NOT_SENT, Duration.ofSeconds(after == null ? 30 : after), error);
        }
        return new NoticeOutcome(neverLeft(t) ? Outcome.NOT_SENT : Outcome.UNKNOWN, null, error);
    }

    private static boolean neverLeft(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            Throwable cause = c;
            if (NEVER_LEFT.stream().anyMatch(type -> type.isInstance(cause))) {
                return true;
            }
        }
        return false;
    }
}
