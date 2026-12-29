package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.ResendSender;
import com.maxsolch.shop.mail.infra.ResendClient;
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
 * The way a letter goes out: Resend when it is set up, and the shop's mailbox for everything Resend refuses. Whether
 * an address is bad is the mailbox's word: Resend's refusal does not tell it from other mistakes.
 */
@Slf4j
@Component
class MailRoute {

    private final ResendAccount resend;
    private final ResendClient client;
    private final SmtpClient smtp;

    MailRoute(ResendAccount resend, ResendClient client, SmtpClient smtp) {
        this.resend = resend;
        this.client = client;
        this.smtp = smtp;
    }

    /**
     * @param scope    tells apart equal letters about different events; the same on every attempt
     * @param canRetry the caller comes back soon: when it is not known whether Resend took the letter, ask it again
     *                 instead of sending a possible second copy from the mailbox
     */
    SmtpClient.Result send(Mailbox box, String scope, Letter letter, Letter.Attachment attachment, boolean canRetry) {
        Optional<ResendSender> sender = resend.current();
        if (sender.isEmpty()) {
            return smtp.send(box, letter, attachment);
        }
        ResendClient.Answer a = client.send(sender.get(), box.address(), letter, attachment, key(scope, letter, attachment));
        resend.note(a);
        if (a.outcome() == ResendClient.Outcome.TAKEN) {
            return new SmtpClient.Result(true, false, null);
        }
        if (a.outcome() == ResendClient.Outcome.UNSURE && canRetry) {
            return new SmtpClient.Result(false, false, a.error());
        }
        log.info("the letter goes from the mailbox: {}", a.error());
        return smtp.send(box, letter, attachment);
    }

    /** One way only, without the spare one: it would hide that the first does not work. */
    SmtpClient.Result check(Mailbox box, Letter letter) {
        Optional<ResendSender> sender = resend.current();
        if (sender.isEmpty() && resend.view() != null) {
            return new SmtpClient.Result(false, false, "Resend: the key does not open on this server, enter it again");
        }
        if (sender.isEmpty()) {
            return smtp.send(box, letter, null);
        }
        ResendClient.Answer a = client.send(sender.get(), box.address(), letter, null, UUID.randomUUID().toString());
        resend.note(a);
        return new SmtpClient.Result(a.outcome() == ResendClient.Outcome.TAKEN, false, a.error());
    }

    private static String key(String scope, Letter l, Letter.Attachment attachment) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (String part : new String[]{scope, l.to(), l.subject(), l.html(), l.text()}) {
                byte[] bytes = String.valueOf(part).getBytes(StandardCharsets.UTF_8);
                sha.update(ByteBuffer.allocate(4).putInt(bytes.length).flip());
                sha.update(bytes);
            }
            if (attachment != null) {
                sha.update(attachment.bytes());
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
