package com.maxsolch.shop.preorder.app;

import com.maxsolch.shop.notification.app.CustomerOutbox;
import com.maxsolch.shop.preorder.domain.PreorderNotice;
import com.maxsolch.shop.preorder.domain.PreorderNotice.Kind;
import com.maxsolch.shop.preorder.domain.PreorderSubscription;
import com.maxsolch.shop.preorder.infra.PreorderProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * What the people of a queue are to be told, written down in the transaction that changes their place
 * ({@link CustomerOutbox}); {@link PreorderNotifier} turns it into words when it goes out. The place must have its
 * new state already: the occasion of a message is that state, so a repeat of the same change says nothing new.
 */
@Component
public class PreorderNotices {

    /** The request «Take back» itself takes time after the button was pressed. */
    private static final Duration ON_THE_WAY = Duration.ofSeconds(10);

    private final CustomerOutbox outbox;
    private final Clock clock;
    private final PreorderProperties props;

    public PreorderNotices(CustomerOutbox outbox, Clock clock, PreorderProperties props) {
        this.outbox = outbox;
        this.clock = clock;
        this.props = props;
    }

    public void subscribed(PreorderSubscription s) {
        put(Kind.SUBSCRIBED, s, "", PreorderNotice.of(s.getId()));
    }

    /** Units are kept for the customer until the hold ends. */
    public void holdGranted(PreorderSubscription s) {
        putAfterArrival(Kind.HOLD, s, s.getNotifiedAt(), PreorderNotice.of(s.getId()).until(s.getHoldUntil()));
    }

    /** «Everybody at once» arrival: the first to buy wins. */
    public void arrived(PreorderSubscription s) {
        putAfterArrival(Kind.ARRIVED, s, s.getNotifiedAt(), PreorderNotice.of(s.getId()).until(s.getHoldUntil()));
    }

    public void holdEnding(PreorderSubscription s) {
        put(Kind.HOLD_ENDING, s, s.getHoldUntil(), PreorderNotice.of(s.getId()).until(s.getHoldUntil()));
    }

    public void holdExpired(PreorderSubscription s) {
        put(Kind.HOLD_EXPIRED, s, "", PreorderNotice.of(s.getId()));
    }

    /** Goods arrived but not enough: still waiting, {@code position} in line. */
    public void stillWaiting(PreorderSubscription s, int position) {
        putAfterArrival(Kind.STILL_WAITING, s, clock.instant(), PreorderNotice.of(s.getId()).at(position));
    }

    /**
     * The arrival is taken back: its message is not sent. False when it is too late — the person knows, or has had the time to
     * find it out in the shop.
     */
    public boolean unsaid(Kind kind, PreorderSubscription s) {
        Instant told = s.getNotifiedAt();
        boolean fresh = kind == Kind.STILL_WAITING || told != null && clock.instant().isBefore(told.plus(props.getPreorder().getNoticeDelay()).plus(ON_THE_WAY));
        return fresh && outbox.withdraw(kind.code(), s.getUserId(), PreorderNotice.of(s.getId()));
    }

    /** The shop closed the place: BATCH_CANCELLED, PRODUCT_GONE or ADMIN. */
    public void closed(PreorderSubscription s, String reason) {
        put(Kind.CLOSED, s, "", PreorderNotice.of(s.getId()).because(reason));
    }

    /** The batch that was to bring the goods is cancelled; the customer stays in line without a date. */
    public void batchCancelled(PreorderSubscription s) {
        put(Kind.BATCH_CANCELLED, s, clock.instant(), PreorderNotice.of(s.getId()));
    }

    private void put(Kind kind, PreorderSubscription s, Object occasion, PreorderNotice facts) {
        put(kind, s, occasion, facts, Duration.ZERO);
    }

    private void putAfterArrival(Kind kind, PreorderSubscription s, Object occasion, PreorderNotice facts) {
        put(kind, s, occasion, facts, props.getPreorder().getNoticeDelay());
    }

    private void put(Kind kind, PreorderSubscription s, Object occasion, PreorderNotice facts, Duration after) {
        outbox.put(kind.code(), s.getUserId(), s.getId() + "|" + stamp(occasion), facts, after);
    }

    /** Microseconds, as the database keeps them. */
    private static String stamp(Object occasion) {
        return occasion instanceof Instant t ? t.getEpochSecond() + "." + t.getNano() / 1000 : String.valueOf(occasion);
    }
}
