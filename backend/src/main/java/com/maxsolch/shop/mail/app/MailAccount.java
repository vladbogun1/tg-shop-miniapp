package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.infra.MailProperties;
import com.maxsolch.shop.mail.infra.MailboxStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.Hkdf;
import com.maxsolch.shop.platform.security.SealedText;
import com.maxsolch.shop.platform.web.CurrentActor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;

/**
 * Which mailbox the shop writes from: the one entered in the admin panel, else the server's ({@code MAIL_*}).
 *
 * <p>The password is encrypted with a key derived from the JWT secret. On another server (a stand with a copy of the
 * shop's database) it does not open, and the stand cannot write to customers from the shop's address.
 */
@Slf4j
@Service
public class MailAccount {

    public enum Source { ADMIN, SERVER }

    /**
     * @param box    null while there is nothing to send from
     * @param source null while nothing is entered anywhere
     * @param broken a mailbox was entered, but its password does not open here: it has to be entered again
     */
    record State(Mailbox box, Source source, boolean broken) {
    }

    private static final byte[] SALT = "tg-shop-v2/mail".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO = "mail-account-aes".getBytes(StandardCharsets.US_ASCII);

    private final MailboxStore store;
    private final MailProperties server;
    private final SmtpClient smtp;
    private final AdminAuditService audit;
    private final CurrentActor actor;
    private final Clock clock;
    private final SealedText box;

    public MailAccount(MailboxStore store, MailProperties server, SmtpClient smtp, AppProperties props,
                       AdminAuditService audit, CurrentActor actor, Clock clock) {
        this.store = store;
        this.server = server;
        this.smtp = smtp;
        this.audit = audit;
        this.actor = actor;
        this.clock = clock;
        this.box = sealer(props);
    }

    /** Encrypts what this module keeps in the database. */
    static SealedText sealer(AppProperties props) {
        return new SealedText(Hkdf.derive(Base64.getDecoder().decode(props.getSecurity().getJwtSecret()), SALT, INFO, 32));
    }

    /** Read on every call: a new mailbox works at once on every instance of the backend. */
    Optional<Mailbox> current() {
        return Optional.ofNullable(state().box());
    }

    State state() {
        MailboxStore.Row row = store.find().orElse(null);
        if (row == null) {
            String password = server.configured() ? Mailbox.password(server.getPassword()) : null;
            return password == null ? new State(null, null, false)
                    : new State(new Mailbox(server.getUsername().trim(), password), Source.SERVER, false);
        }
        try {
            byte[] password = box.open(row.sealedPassword(), owner(row.address()));
            return new State(new Mailbox(row.address(), new String(password, StandardCharsets.UTF_8)), Source.ADMIN, false);
        } catch (IllegalStateException e) {
            // Not the server's mailbox instead: letters would silently go out from another address.
            log.warn("The mailbox password from the admin panel does not open (another JWT_SECRET?): enter it again");
            return new State(null, Source.ADMIN, true);
        }
    }

    /** Signs in to the mail server first: a mistyped password must not replace a working one. Not in a transaction. */
    public void connect(String rawAddress, String rawPassword) {
        String address = Letter.address(rawAddress);
        if (address == null) {
            throw new DomainException.BadRequest(MailError.BAD_ADDRESS);
        }
        String password = Mailbox.password(rawPassword);
        if (password == null) {
            throw new DomainException.BadRequest(MailError.PASSWORD_REQUIRED);
        }
        switch (smtp.signIn(new Mailbox(address, password))) {
            case REFUSED -> throw new DomainException.BadRequest(MailError.LOGIN_REFUSED);
            case UNREACHABLE -> throw new DomainException.Conflict(MailError.UNREACHABLE);
            case OK -> {
                String sealed = box.seal(password.getBytes(StandardCharsets.UTF_8), owner(address));
                store.save(new MailboxStore.Row(address, sealed), actor.userId(), clock.instant());
                audit.record("MAIL_ACCOUNT_SET", "SETTINGS", null, "Почта магазина: " + address);
            }
        }
    }

    /** Forgets the mailbox entered in the admin panel; the server's one, if any, is used again. */
    public void disconnect() {
        if (store.delete()) {
            audit.record("MAIL_ACCOUNT_REMOVE", "SETTINGS", null, "Почта магазина отключена");
        }
    }

    /** The address is a part of the seal: with only the database one cannot point the password to another mailbox. */
    private static String owner(String address) {
        return "mail-account:" + address;
    }
}
