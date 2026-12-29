package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.ResendSender;
import com.maxsolch.shop.mail.infra.ResendClient;
import com.maxsolch.shop.mail.infra.ResendStore;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.SealedText;
import com.maxsolch.shop.platform.web.CurrentActor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Resend: letters go through it from the shop's own domain. An addition to {@link MailAccount}, never a replacement:
 * that mailbox takes over what Resend refuses (100 letters a day on the free plan) and gets the customers' answers.
 */
@Slf4j
@Service
public class ResendAccount {

    /**
     * For the settings page.
     *
     * @param broken  the key does not open on this server: enter it again
     * @param problem why Resend did not take the last letter (QUOTA, KEY, DOMAIN, OTHER), null = it did
     * @param usage   null = Resend has not named the number (no letter since it was connected, or a paid plan)
     */
    public record View(String from, boolean broken, String problem, String problemText, Instant problemAt,
                       ResendUsage.UsedToday usage) {
    }

    private final ResendStore store;
    private final ResendClient client;
    private final MailAccount mailbox;
    private final AppProperties props;
    private final AdminAuditService audit;
    private final CurrentActor actor;
    private final ResendUsage usage;
    private final Clock clock;
    private final SealedText box;

    public ResendAccount(ResendStore store, ResendClient client, MailAccount mailbox, AppProperties props,
                         AdminAuditService audit, CurrentActor actor, ResendUsage usage, Clock clock) {
        this.store = store;
        this.client = client;
        this.mailbox = mailbox;
        this.props = props;
        this.audit = audit;
        this.actor = actor;
        this.usage = usage;
        this.clock = clock;
        this.box = MailAccount.sealer(props);
    }

    /** Empty = not set up here (or the key does not open): letters go from the mailbox. */
    Optional<ResendSender> current() {
        return store.find().map(this::open);
    }

    /** Null while nothing is entered. */
    View view() {
        return store.find().map(r -> new View(r.address(), open(r) == null,
                r.problem() == null ? null : r.problem().name(), r.problemText(), r.problemAt(),
                usage.today())).orElse(null);
    }

    /**
     * Sends a letter to the shop's mailbox first and stores the key only when Resend takes it: a key that may only send
     * cannot be checked in another way. Not in a transaction.
     */
    public void connect(String rawAddress, String rawKey) {
        Mailbox shop = mailbox.current().orElseThrow(() -> new DomainException.Conflict(MailError.NOT_CONFIGURED));
        String address = Letter.address(rawAddress);
        if (address == null) {
            throw new DomainException.BadRequest(MailError.BAD_ADDRESS);
        }
        String key = Mailbox.password(rawKey);
        // The key goes into an HTTP header
        if (key == null || !key.matches("[\\x21-\\x7e]+")) {
            throw new DomainException.BadRequest(MailError.RESEND_KEY_REQUIRED);
        }
        ResendSender sender = new ResendSender(address, key);
        Letter letter = LetterLayout.letter(shop.address(), TestLetter.content(props.getSite().getBaseUrl()));
        ResendClient.Answer answer = client.send(sender, shop.address(), letter, null, UUID.randomUUID().toString());
        if (answer.outcome() != ResendClient.Outcome.TAKEN) {
            log.info("resend is not connected: {}", answer.error());
            throw refusal(answer);
        }
        store.save(address, box.seal(key.getBytes(StandardCharsets.UTF_8), owner(address)), actor.userId(), clock.instant());
        usage.note(answer.usedToday());
        audit.record("MAIL_RESEND_SET", "SETTINGS", null, "Письма через Resend: " + address);
    }

    public void disconnect() {
        if (store.delete()) {
            audit.record("MAIL_RESEND_REMOVE", "SETTINGS", null, "Resend отключён, письма идут с почты магазина");
        }
    }

    /** Remembers for the settings page how the last letter went. */
    void note(ResendClient.Answer answer) {
        // A refusal without the number says nothing about it; a taken letter without it means there is no daily limit.
        if (answer.usedToday() != null || answer.outcome() == ResendClient.Outcome.TAKEN) {
            usage.note(answer.usedToday());
        }
        if (answer.outcome() == ResendClient.Outcome.TAKEN) {
            store.works();
        } else {
            store.problem(answer.problem(), answer.error(), clock.instant());
        }
    }

    private static DomainException refusal(ResendClient.Answer answer) {
        if (answer.outcome() == ResendClient.Outcome.UNSURE) {
            return new DomainException.Conflict(MailError.UNREACHABLE);
        }
        return switch (answer.problem()) {
            case QUOTA -> new DomainException.Conflict(MailError.RESEND_QUOTA);
            case KEY -> new DomainException.BadRequest(MailError.RESEND_KEY_REFUSED);
            case DOMAIN -> new DomainException.BadRequest(MailError.RESEND_DOMAIN);
            case OTHER -> new DomainException.Conflict(MailError.RESEND_REFUSED);
        };
    }

    /** Null when the key was sealed by another server. */
    private ResendSender open(ResendStore.Row row) {
        try {
            byte[] key = box.open(row.sealedKey(), owner(row.address()));
            return new ResendSender(row.address(), new String(key, StandardCharsets.UTF_8));
        } catch (IllegalStateException e) {
            log.warn("The Resend key does not open (another JWT_SECRET?), letters go from the mailbox: enter it again");
            return null;
        }
    }

    private static String owner(String address) {
        return "mail-resend:" + address;
    }
}
