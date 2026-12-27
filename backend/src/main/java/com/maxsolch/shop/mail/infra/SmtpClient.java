package com.maxsolch.shop.mail.infra;

import com.maxsolch.shop.mail.domain.Letter;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Hands one letter to the mail server; every step has a timeout. Never called inside a database transaction. */
@Component
public class SmtpClient {

    private static final String TIMEOUT_MS = "15000";

    /**
     * @param ok        the server took the letter (whether it reached the inbox is not known)
     * @param permanent the address does not exist: trying again is useless
     */
    public record Result(boolean ok, boolean permanent, String error) {

        private static final Result OK = new Result(true, false, null);
    }

    private final MailProperties props;
    private final JavaMailSenderImpl sender;

    public SmtpClient(MailProperties props) {
        this.props = props;
        this.sender = new JavaMailSenderImpl();
        sender.setHost(props.getHost());
        sender.setPort(props.getPort());
        sender.setUsername(props.getUsername());
        // Google shows an app password in groups of four letters; it is accepted without the spaces
        sender.setPassword(props.getPassword() == null ? null : props.getPassword().replace(" ", ""));
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties p = sender.getJavaMailProperties();
        p.setProperty("mail.smtp.auth", "true");
        p.setProperty("mail.smtp.starttls.enable", String.valueOf(props.isTls()));
        p.setProperty("mail.smtp.starttls.required", String.valueOf(props.isTls()));
        p.setProperty("mail.smtp.connectiontimeout", TIMEOUT_MS);
        p.setProperty("mail.smtp.timeout", TIMEOUT_MS);
        p.setProperty("mail.smtp.writetimeout", TIMEOUT_MS);
    }

    public boolean configured() {
        return props.configured();
    }

    /** The address the letters come from. */
    public String from() {
        return props.getUsername();
    }

    /** @param attachment may be null */
    public Result send(Letter letter, Letter.Attachment attachment) {
        try {
            sender.send(message(letter, attachment));
            return Result.OK;
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            return new Result(false, badAddress(e), reason(e));
        }
    }

    private MimeMessage message(Letter letter, Letter.Attachment attachment)
            throws MessagingException, UnsupportedEncodingException {
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        h.setFrom(new InternetAddress(props.getUsername(), props.getFromName(), StandardCharsets.UTF_8.name()));
        h.setTo(letter.to());
        h.setSubject(letter.subject());
        h.setText(letter.text(), letter.html());
        // Not a newsletter: no auto-replies to it, please
        message.setHeader("Auto-Submitted", "auto-generated");
        if (attachment != null) {
            h.addAttachment(attachment.fileName(), new ByteArrayResource(attachment.bytes()), attachment.contentType());
        }
        return message;
    }

    /** The server refused the recipient itself (5xx on the address), not the whole session. */
    private static boolean badAddress(Exception e) {
        if (!(e instanceof MailSendException send)) {
            return false;
        }
        for (Exception inner : send.getMessageExceptions()) {
            if (inner instanceof SendFailedException f && f.getInvalidAddresses() != null
                    && f.getInvalidAddresses().length > 0) {
                return true;
            }
        }
        return false;
    }

    private static String reason(Exception e) {
        Throwable t = e;
        if (e instanceof MailSendException send && send.getMessageExceptions().length > 0) {
            t = send.getMessageExceptions()[0];
        }
        while (t.getCause() != null) {
            t = t.getCause();
        }
        String text = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return text.replaceAll("\\s+", " ").trim();
    }
}
