package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.Relay;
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
     * @param relays the mailing services that are set up, in the order they are asked in; the mailbox comes after them
     */
    public record Status(boolean configured, String from, String source, boolean broken, long waiting, long failed,
                         Instant lastSentAt, String lastError, List<RelayAccounts.View> relays) {
    }

    /** What the mail server said to a letter sent at once. */
    public record Sent(boolean ok, boolean badAddress, String error) {
    }

    private static final Duration UNDELIVERED_FOR = Duration.ofDays(14);

    private final MailOutboxStore outbox;
    private final MailRoute route;
    private final MailAccount account;
    private final RelayAccounts relays;
    private final Clock clock;

    Mailer(MailOutboxStore outbox, MailRoute route, MailAccount account, RelayAccounts relays, Clock clock) {
        this.outbox = outbox;
        this.route = route;
        this.account = account;
        this.relays = relays;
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
        return queue(key, kind, refId, to, content, null);
    }

    /** The same, but the letter waits until {@code sendAt} (null = no) and can be taken back before that ({@link #drop}). */
    public boolean queue(String key, String kind, byte[] refId, String to, LetterLayout.Content content, Instant sendAt) {
        Instant now = clock.instant();
        return enabled() && outbox.add(key, kind, refId, LetterLayout.letter(to, content), sendAt == null ? now : sendAt, now);
    }

    /** The key of the newest letter of this kind about {@code refId} that nobody has tried to send yet. */
    public Optional<String> waiting(byte[] refId, String kind) {
        return outbox.untried(refId, kind);
    }

    /** Sends a waiting letter at another moment. False = it is not waiting: sent, being sent or never queued. */
    public boolean hold(String key, Instant sendAt) {
        return outbox.hold(key, sendAt);
    }

    /** Takes a waiting letter back as if it had never been written. False as in {@link #hold}. */
    public boolean drop(String key) {
        return outbox.drop(key);
    }

    /** Waits for the mail server's answer; for the caller that repeats by itself. Not inside a transaction. */
    public Sent sendNow(String to, LetterLayout.Content content, Letter.Attachment attachment) {
        return sent(route.send(mailbox(), "now", LetterLayout.letter(to, content), attachment, false));
    }

    /** A letter that shows whether one way works, without the spare ones; {@code via} null = the way letters go first. */
    Sent check(String to, Relay via, LetterLayout.Content content) {
        return sent(route.check(mailbox(), via, LetterLayout.letter(to, content)));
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

    /** The newest letter about {@code refId}, except those held for later. */
    public Optional<LetterState> latest(byte[] refId) {
        return outbox.latest(refId, clock.instant()).map(s -> new LetterState(s.status(), s.at()));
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
                relays.views());
    }
}
