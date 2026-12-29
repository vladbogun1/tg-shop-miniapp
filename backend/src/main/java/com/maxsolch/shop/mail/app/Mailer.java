package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.infra.MailOutboxStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The shop's mail: a letter is put into the queue (in the caller's transaction, so it exists exactly when the event
 * does) and {@link MailJobs} sends it. What the letters say is the business of the module that writes them.
 */
@Service
public class Mailer {

    /**
     * How the mailbox is doing, for the settings page.
     *
     * @param from   the shop's mailbox, null while mail is not set up
     * @param source ADMIN = entered in the panel, SERVER = from the server's environment, null = nowhere
     * @param broken entered in the panel, but the password does not open on this server: enter it again
     * @param resend the way letters go first, null = not set up: they go from the mailbox
     */
    public record Status(boolean configured, String from, String source, boolean broken, long waiting, long failed,
                         Instant lastSentAt, String lastError, ResendAccount.View resend) {
    }

    /** What the mail server said to a letter sent at once. */
    public record Sent(boolean ok, boolean badAddress, String error) {
    }

    private static final Duration UNDELIVERED_FOR = Duration.ofDays(14);

    private final MailOutboxStore outbox;
    private final MailRoute route;
    private final MailAccount account;
    private final ResendAccount resend;
    private final Clock clock;

    Mailer(MailOutboxStore outbox, MailRoute route, MailAccount account, ResendAccount resend, Clock clock) {
        this.outbox = outbox;
        this.route = route;
        this.account = account;
        this.resend = resend;
        this.clock = clock;
    }

    /** The mailbox is set up; without it nothing is queued or sent. */
    public boolean enabled() {
        return account.current().isPresent();
    }

    /**
     * @param key   one event = one key: the second letter with the same key is not stored
     * @param kind  type of the journal line
     * @param refId what the letter is about (an order), may be null
     * @return whether the letter is in the queue now because of this call
     */
    public boolean queue(String key, String kind, byte[] refId, String to, LetterLayout.Content content) {
        return enabled() && outbox.add(key, kind, refId, LetterLayout.letter(to, content), clock.instant());
    }

    /** Waits for the mail server's answer; for the caller that repeats by itself. Not inside a transaction. */
    public Sent sendNow(String to, LetterLayout.Content content, Letter.Attachment attachment) {
        return sent(route.send(mailbox(), "now", LetterLayout.letter(to, content), attachment, false));
    }

    /** A letter that shows whether the way letters go first works, without the spare one. */
    Sent check(String to, LetterLayout.Content content) {
        return sent(route.check(mailbox(), LetterLayout.letter(to, content)));
    }

    private Mailbox mailbox() {
        return account.current().orElseThrow(() -> new DomainException.Conflict(MailError.NOT_CONFIGURED));
    }

    private static Sent sent(SmtpClient.Result r) {
        return new Sent(r.ok(), r.permanent(), r.error());
    }

    /** Drops the letters about {@code refId} that are still waiting (the address turned out to be wrong). */
    public void cancel(byte[] refId) {
        outbox.cancel(refId, clock.instant());
    }

    /** @param status PENDING, SENT, FAILED or CANCELLED */
    public record LetterState(String status, Instant at) {
    }

    /** The newest letter about {@code refId}. */
    public Optional<LetterState> latest(byte[] refId) {
        return outbox.latest(refId).map(s -> new LetterState(s.status(), s.at()));
    }

    /** A letter that did not reach anybody: the customer still knows nothing. */
    public record Undelivered(long id, byte[] refId, String recipient, String error, Instant at) {
    }

    /** One per subject, of the last two weeks, newest first; a newer letter about the same thing takes it off. */
    public List<Undelivered> undelivered(int limit) {
        return outbox.undelivered(clock.instant().minus(UNDELIVERED_FOR), limit).stream()
                .map(u -> new Undelivered(u.id(), u.refId(), u.recipient(), u.error(), u.at())).toList();
    }

    public Status status() {
        MailOutboxStore.Health h = outbox.health(clock.instant().minus(Duration.ofDays(7)));
        MailAccount.State s = account.state();
        return new Status(s.box() != null, s.box() == null ? null : s.box().address(),
                s.source() == null ? null : s.source().name(), s.broken(), h.waiting(), h.failed(), h.lastSent(), h.lastError(),
                resend.view());
    }
}
