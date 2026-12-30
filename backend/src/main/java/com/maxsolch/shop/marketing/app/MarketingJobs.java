package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.marketing.domain.AdEvent;
import com.maxsolch.shop.marketing.domain.AdTouch;
import com.maxsolch.shop.marketing.infra.AdTouchStore;
import com.maxsolch.shop.marketing.infra.MarketingOutboxStore;
import com.maxsolch.shop.marketing.infra.TikTokEventsClient;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Background work of the ads: finds missed orders, sends the outbox to TikTok, forgets old click ids. */
@Slf4j
@Component
class MarketingJobs {

    /** 20 events of at most 15 s fit into the lock. */
    private static final int BATCH = 20;
    private static final Duration KEEP = Duration.ofDays(90);

    private final MarketingOutboxStore outbox;
    private final AdTouchStore touches;
    private final TikTokEventsClient tiktok;
    private final AdEventQueue events;
    private final AdOrders orders;
    private final Clock clock;

    MarketingJobs(MarketingOutboxStore outbox, AdTouchStore touches, TikTokEventsClient tiktok, AdEventQueue events,
                  AdOrders orders, Clock clock) {
        this.outbox = outbox;
        this.touches = touches;
        this.tiktok = tiktok;
        this.events = events;
        this.orders = orders;
        this.clock = clock;
    }

    /** Orders whose event was lost, and visits tied to their customer only after the order. */
    @SchedulerLock(name = "MarketingJobs.reconcile", lockAtMostFor = "PT9M", lockAtLeastFor = "PT30S")
    @Scheduled(cron = "${app.marketing.reconcile-cron:0 */10 * * * *}")
    public void reconcile() {
        orders.recentCustomers().forEach(user -> quietly(() -> orders.reconcile(user)));
        orders.recentlyMarked().forEach(order -> quietly(() -> orders.sync(order)));
    }

    /** One failure must not stop the others. */
    private static void quietly(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("Ad attribution: reconciliation failed: {}", e.toString());
        }
    }

    /**
     * One event at a time and outside any transaction. A crash between the send and the mark repeats the event with the
     * same id, which TikTok counts once.
     */
    @SchedulerLock(name = "MarketingJobs.send", lockAtMostFor = "PT6M", lockAtLeastFor = "PT5S")
    @Scheduled(cron = "${app.marketing.send-cron:15,45 * * * * *}")
    public void send() {
        if (events.active()) {
            outbox.due(clock.instant(), BATCH).forEach(this::send);
        }
    }

    /** Click ids and sent events are needed for a while only; the counts of the report stay. */
    @SchedulerLock(name = "MarketingJobs.forget", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    @Scheduled(cron = "${app.marketing.forget-cron:0 40 4 * * *}")
    public void forget() {
        Instant before = clock.instant().minus(KEEP);
        touches.forgetClickIds(before);
        outbox.forget(before);
    }

    private void send(AdEvent event) {
        Instant now = clock.instant();
        AdTouch touch = touches.byId(event.touchId()).orElse(null);
        if (touch == null || !touch.sendable()) {
            outbox.skipped(event.id(), "refused", now);
            return;
        }
        if (event.expired(now)) {
            outbox.skipped(event.id(), "too old", now);
            return;
        }
        TikTokEventsClient.Result result = tiktok.send(event, touch.ttclid());
        if (result.ok()) {
            outbox.sent(event.id(), now);
        } else if (result.permanent() || event.lastAttempt()) {
            log.warn("TikTok event {} given up: {}", event.key(), result.error());
            outbox.dead(event.id(), result.error(), now);
        } else {
            outbox.retry(event.id(), result.error(), now.plus(event.backoff()));
        }
    }
}
