package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.infra.RelayClient.Answer;
import com.maxsolch.shop.mail.infra.RelayClient.Outcome;
import com.maxsolch.shop.mail.infra.SmtpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * The way a letter goes out: the mailing services that are set up, one after another, and the shop's mailbox for
 * everything they refuse. Whether an address is bad is the mailbox's word: a service's refusal does not tell it from
 * other mistakes.
 */
@Slf4j
@Component
class MailRoute {

    private final RelayAccounts relays;
    private final SmtpClient smtp;

    MailRoute(RelayAccounts relays, SmtpClient smtp) {
        this.relays = relays;
        this.smtp = smtp;
    }

    /**
     * @param scope    tells apart equal letters about different events; the same on every attempt
     * @param canRetry the caller comes back soon: when it is not known whether a service took the letter, ask it again
     *                 instead of sending a possible second copy another way
     */
    SmtpClient.Result send(Mailbox box, String scope, Letter letter, Letter.Attachment attachment, boolean canRetry) {
        String key = key(scope, letter, attachment);
        for (Relay relay : relays.connected()) {
            Optional<Answer> answer = relays.send(relay, box.address(), letter, attachment, key);
            if (answer.isEmpty()) {
                continue;
            }
            Answer a = answer.get();
            if (a.outcome() == Outcome.TAKEN) {
                return new SmtpClient.Result(true, false, null);
            }
            if (a.outcome() == Outcome.UNSURE && canRetry) {
                return new SmtpClient.Result(false, false, a.error());
            }
            log.info("the letter goes another way: {}", a.error());
        }
        return smtp.send(box, letter, attachment);
    }

    /**
     * One way only, without the spare ones: they would hide that it does not work.
     *
     * @param via which service, null = the way letters go first
     */
    SmtpClient.Result check(Mailbox box, Relay via, Letter letter) {
        Optional<Relay> relay = via != null ? Optional.of(via) : relays.connected().stream().findFirst();
        if (relay.isEmpty()) {
            return smtp.send(box, letter, null);
        }
        return relays.send(relay.get(), box.address(), letter, null, newKey())
                .map(a -> new SmtpClient.Result(a.outcome() == Outcome.TAKEN, false, a.error()))
                .orElseGet(() -> new SmtpClient.Result(false, false,
                        relay.get().title() + ": not set up here, or the key does not open on this server"));
    }

    /** For a letter that is not repeated. */
    static String newKey() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    private static String key(String scope, Letter l, Letter.Attachment attachment) {
        MessageDigest sha = digest();
        for (String part : new String[]{scope, l.to(), l.subject(), l.html(), l.text()}) {
            byte[] bytes = String.valueOf(part).getBytes(StandardCharsets.UTF_8);
            sha.update(ByteBuffer.allocate(4).putInt(bytes.length).flip());
            sha.update(bytes);
        }
        if (attachment != null) {
            sha.update(attachment.bytes());
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
