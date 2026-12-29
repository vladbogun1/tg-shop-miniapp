package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.QueuedLetter;
import com.maxsolch.shop.mail.infra.MailOutboxStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Sends the queued letters and forgets old ones. */
@Slf4j
@Component
class MailJobs {

    /** 3 letters of at most 3 min each (Resend 41 s, Brevo 41 s, then the mailbox 1.5 min) fit into the lock. */
    private static final int BATCH = 3;
    /** Longer than one attempt can take. */
    private static final Duration HOLD = Duration.ofMinutes(10);
    private static final Duration KEEP = Duration.ofDays(90);

    private final MailOutboxStore outbox;
    private final MailRoute route;
    private final MailAccount account;
    private final ActivityLog activity;
    private final Clock clock;

    MailJobs(MailOutboxStore outbox, MailRoute route, MailAccount account, ActivityLog activity, Clock clock) {
        this.outbox = outbox;
        this.route = route;
        this.account = account;
        this.activity = activity;
        this.clock = clock;
    }

    /** Outside any transaction. A crash between the send and the mark sends the letter once more. */
    @SchedulerLock(name = "MailJobs.send", lockAtMostFor = "PT10M", lockAtLeastFor = "PT2S")
    @Scheduled(fixedDelayString = "${app.mail.send-ms:10000}", initialDelay = 20_000)
    public void send() {
        account.current().ifPresent(from -> outbox.due(clock.instant(), BATCH).forEach(l -> send(from, l)));
    }

    @SchedulerLock(name = "MailJobs.forget", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    @Scheduled(cron = "${app.mail.forget-cron:0 50 4 * * *}")
    public void forget() {
        outbox.forget(clock.instant().minus(KEEP));
    }

    private void send(Mailbox from, QueuedLetter l) {
        if (!outbox.claim(l, clock.instant(), HOLD)) {
            return;
        }
        // A mailing service gets a second chance a minute later; after that the customer waits no more
        SmtpClient.Result result = route.send(from, "queue:" + l.id(), l.letter(), null, l.attempts() == 0);
        Instant now = clock.instant();
        if (result.ok()) {
            outbox.sent(l.id(), now);
            activity.record(entry(l));
        } else if (result.permanent() || l.lastAttempt()) {
            log.warn("mail {} ({}) given up: {}", l.id(), l.kind(), result.error());
            outbox.failed(l.id(), result.error(), now);
            activity.record(entry(l).failed(result.permanent() ? "BAD_ADDRESS" : "MAIL_FAILED", result.error()));
        } else {
            log.info("mail {} ({}) will be tried again: {}", l.id(), l.kind(), result.error());
            outbox.retry(l.id(), result.error(), now.plus(l.pause()));
        }
    }

    private static ActivityLog.Entry entry(QueuedLetter l) {
        return ActivityLog.Entry.of(ActivityLog.MAIL, l.kind()).order(l.refId())
                .text(l.letter().subject()).detail("to", Letter.mask(l.letter().to()));
    }
}
