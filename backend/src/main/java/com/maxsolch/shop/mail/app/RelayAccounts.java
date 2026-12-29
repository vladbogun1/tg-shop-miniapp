package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender;
import com.maxsolch.shop.mail.domain.RelaySender.Problem;
import com.maxsolch.shop.mail.infra.RelayClient;
import com.maxsolch.shop.mail.infra.RelayClient.Answer;
import com.maxsolch.shop.mail.infra.RelayClient.Outcome;
import com.maxsolch.shop.mail.infra.RelayStore;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.SealedText;
import com.maxsolch.shop.platform.web.CurrentActor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The mailing services ({@link Relay}): letters go through them from the shop's own domain. An addition to
 * {@link MailAccount}, never a replacement: that mailbox takes over what they refuse and gets the customers' answers.
 */
@Slf4j
@Service
public class RelayAccounts {

    /**
     * For the settings page.
     *
     * @param broken  the key does not open on this server: enter it again
     * @param problem why the service did not take the last letter (QUOTA, KEY, DOMAIN, OTHER), null = it did
     * @param usage   null = not known (no letter since it was connected, or a paid plan)
     */
    public record View(Relay relay, String from, boolean broken, String problem, String problemText, Instant problemAt,
                       RelayUsage.UsedToday usage) {
    }

    private final RelayStore store;
    private final Map<Relay, RelayClient> clients = new EnumMap<>(Relay.class);
    private final MailAccount mailbox;
    private final AppProperties props;
    private final AdminAuditService audit;
    private final CurrentActor actor;
    private final RelayUsage usage;
    private final Clock clock;
    private final SealedText box;

    public RelayAccounts(RelayStore store, List<RelayClient> clients, MailAccount mailbox, AppProperties props,
                         AdminAuditService audit, CurrentActor actor, RelayUsage usage, Clock clock) {
        this.store = store;
        clients.forEach(c -> this.clients.put(c.relay(), c));
        this.mailbox = mailbox;
        this.props = props;
        this.audit = audit;
        this.actor = actor;
        this.usage = usage;
        this.clock = clock;
        this.box = MailAccount.sealer(props);
    }

    /** Those that are set up here, in the order they are asked in; also those whose key does not open. */
    List<Relay> connected() {
        return Arrays.stream(Relay.values()).filter(r -> store.find(r).isPresent()).toList();
    }

    /** Hands the letter over and remembers how it went. Empty = the service is not set up here (or the key does not open). */
    Optional<Answer> send(Relay relay, String replyTo, Letter letter, Letter.Attachment attachment, String key) {
        return store.find(relay).map(row -> open(relay, row)).map(sender -> {
            Answer answer = usage.spent(relay)
                    ? new Answer(Outcome.REFUSED, Problem.QUOTA, relay.title() + ": " + relay.dailyLimit() + " letters today")
                    : clients.get(relay).send(sender, replyTo, letter, attachment, key);
            note(relay, answer);
            return answer;
        });
    }

    List<View> views() {
        return Arrays.stream(Relay.values()).map(this::view).filter(Objects::nonNull).toList();
    }

    private View view(Relay relay) {
        return store.find(relay).map(r -> new View(relay, r.address(), open(relay, r) == null,
                r.problem() == null ? null : r.problem().name(), r.problemText(), r.problemAt(),
                usage.today(relay))).orElse(null);
    }

    /**
     * Sends a letter to the shop's mailbox first and stores the key only when the service takes it: a key that may only
     * send cannot be checked in another way. Not in a transaction.
     */
    public void connect(Relay relay, String rawAddress, String rawKey) {
        Mailbox shop = mailbox.current().orElseThrow(() -> new DomainException.Conflict(MailError.NOT_CONFIGURED));
        String address = Letter.address(rawAddress);
        if (address == null) {
            throw new DomainException.BadRequest(MailError.BAD_ADDRESS);
        }
        String key = Mailbox.password(rawKey);
        // The key goes into an HTTP header
        if (key == null || !key.matches("[\\x21-\\x7e]+")) {
            throw new DomainException.BadRequest(MailError.RELAY_KEY_REQUIRED, relay.title());
        }
        RelaySender sender = new RelaySender(address, key);
        Letter letter = LetterLayout.letter(shop.address(), TestLetter.content(props.getSite().getBaseUrl()));
        RelayClient client = clients.get(relay);
        Answer answer = client.check(sender);
        if (answer.outcome() == Outcome.TAKEN) {
            answer = client.send(sender, shop.address(), letter, null, MailRoute.newKey());
        }
        if (answer.outcome() != Outcome.TAKEN) {
            log.info("{} is not connected: {}", relay, answer.error());
            throw refusal(relay, answer);
        }
        store.save(relay, address, box.seal(key.getBytes(StandardCharsets.UTF_8), owner(relay, address)), actor.userId(),
                clock.instant());
        usage.note(relay, answer);
        audit.record("MAIL_RELAY_SET", "SETTINGS", null, "Письма через " + relay.title() + ": " + address);
    }

    public void disconnect(Relay relay) {
        if (store.delete(relay)) {
            audit.record("MAIL_RELAY_REMOVE", "SETTINGS", null, relay.title() + " отключён");
        }
    }

    /** Remembers for the settings page how the last letter went. */
    private void note(Relay relay, Answer answer) {
        usage.note(relay, answer);
        if (answer.outcome() == Outcome.TAKEN) {
            store.works(relay);
        } else {
            store.problem(relay, answer.problem(), answer.error(), clock.instant());
        }
    }

    private static DomainException refusal(Relay relay, Answer answer) {
        if (answer.outcome() == Outcome.UNSURE) {
            return new DomainException.Conflict(MailError.UNREACHABLE);
        }
        return switch (answer.problem()) {
            case QUOTA -> new DomainException.Conflict(MailError.RELAY_QUOTA, relay.title());
            case KEY -> new DomainException.BadRequest(MailError.RELAY_KEY_REFUSED, relay.title());
            case DOMAIN -> new DomainException.BadRequest(MailError.RELAY_DOMAIN, relay.title());
            case OTHER -> new DomainException.Conflict(MailError.RELAY_REFUSED, relay.title());
        };
    }

    /** Null when the key was sealed by another server. */
    private RelaySender open(Relay relay, RelayStore.Row row) {
        try {
            byte[] key = box.open(row.sealedKey(), owner(relay, row.address()));
            return new RelaySender(row.address(), new String(key, StandardCharsets.UTF_8));
        } catch (IllegalStateException e) {
            log.warn("The {} key does not open (another JWT_SECRET?), letters go another way: enter it again", relay);
            return null;
        }
    }

    /** Part of the seal: changing it makes the stored keys unreadable. */
    private static String owner(Relay relay, String address) {
        return "mail-" + relay.name().toLowerCase() + ":" + address;
    }
}
