package com.maxsolch.shop.notification.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.notification.domain.Notice;
import com.maxsolch.shop.notification.domain.OutboxFilled;
import com.maxsolch.shop.notification.infra.OutboxStore;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.tx.OnCommitted;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Delivers {@link CustomerOutbox}: woken by a commit, and by {@link NotificationOutboxJobs} for whatever was left. A
 * message is claimed right before its call, so two copies of the application never send the same one. Only a message
 * that surely did not go out is tried again; one whose answer was lost, or that was being sent when the application
 * died, ends as UNCERTAIN. No transaction is open during the call.
 */
@Slf4j
@Service
public class OutboxSender {

    /** The worker's name: integration tests run it to the end before going on. */
    public static final String WORKER = "customer-outbox";
    static final int ATTEMPTS = 8;
    /** Longer than a call can take with its deadlines. */
    static final Duration ABANDONED = Duration.ofMinutes(5);
    static final Duration KEEP = Duration.ofDays(90);
    private static final int PAGE = 50;

    private final OutboxStore store;
    private final CustomerBot customer;
    private final List<NoticeWriter> writers;
    private final Clock clock;
    private final ExecutorService worker;
    private final String me = UUID.randomUUID().toString();

    public OutboxSender(OutboxStore store, CustomerBot customer, List<NoticeWriter> writers, Clock clock, Workers workers) {
        this.store = store;
        this.customer = customer;
        this.writers = writers;
        this.clock = clock;
        // one run at work and one waiting are enough: the waiting one will see everything committed meanwhile
        this.worker = workers.bounded(WORKER, 1, new ThreadPoolExecutor.DiscardPolicy(), Duration.ofSeconds(5));
    }

    @OnCommitted
    public void onFilled(OutboxFilled event) {
        worker.execute(this::wake);
    }

    private void wake() {
        try {
            drain();
        } catch (RuntimeException e) {
            log.warn("Outbox: sending stopped, the timer will go on: {}", e.toString());
        }
    }

    /** Sends everything that is due; stops early when Telegram asks to slow down. */
    public int drain() {
        int sent = 0;
        if (!customer.enabled()) {
            return sent;
        }
        List<Notice> page = store.due(clock.instant(), PAGE);
        while (!page.isEmpty()) {
            for (Notice n : page) {
                if (!store.claim(n.id(), me, clock.instant())) {
                    continue;
                }
                NoticeOutcome result = send(n);
                settle(n, result);
                if (result.outcome() == NoticeOutcome.Outcome.SENT) {
                    sent++;
                }
                if (result.pause() != null) {
                    return sent;
                }
            }
            page = store.due(clock.instant(), PAGE);
        }
        return sent;
    }

    /** What a crashed copy of the application left behind, and what is too old to keep. */
    public void tidy() {
        Instant now = clock.instant();
        int lost = store.abandon(now.minus(ABANDONED));
        if (lost > 0) {
            log.warn("Outbox: {} messages were interrupted while being sent, their delivery is unknown", lost);
        }
        store.deleteFinished(now.minus(KEEP), 1000);
    }

    private NoticeOutcome send(Notice n) {
        Optional<NoticeWriter> writer = writers.stream().filter(w -> w.writes(n.kind())).findFirst();
        if (writer.isEmpty()) {
            return new NoticeOutcome(NoticeOutcome.Outcome.REFUSED, null, "nobody writes " + n.kind());
        }
        return customer.send(n.kind() + " not delivered, outbox " + n.id(), n.recipientId(),
                ActivityLog.Entry.bot(n.kind()).toCustomer(n.recipientId()), locale -> writer.get().write(n, locale));
    }

    private void settle(Notice n, NoticeOutcome r) {
        Instant now = clock.instant();
        switch (r.outcome()) {
            case SENT -> store.finish(n.id(), "SENT", null, now);
            case NOTHING -> store.finish(n.id(), "CANCELLED", null, now);
            case REFUSED -> store.finish(n.id(), "FAILED", r.error(), now);
            case UNKNOWN -> store.finish(n.id(), "UNCERTAIN", r.error(), now);
            case NOT_SENT -> retry(n, r, now);
        }
    }

    private void retry(Notice n, NoticeOutcome r, Instant now) {
        int made = n.attempts() + 1;
        if (made >= ATTEMPTS) {
            store.finish(n.id(), "FAILED", r.error(), now);
            return;
        }
        // 30 s, 1, 2, 4 … 32 min
        store.later(n.id(), now.plus(r.pause() != null ? r.pause() : Duration.ofSeconds(30L << (made - 1))), r.error());
    }
}
