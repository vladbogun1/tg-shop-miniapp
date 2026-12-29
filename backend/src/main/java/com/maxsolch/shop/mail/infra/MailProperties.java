package com.maxsolch.shop.mail.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The mail server ({@code app.mail.*}, environment {@code MAIL_*}) and the mailbox used while none is entered in the
 * admin panel. For Gmail the password is an «app password» of the account, not the one a person signs in with.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.mail")
public class MailProperties {

    private String host = "smtp.gmail.com";
    private int port = 587;
    /** Refuse to talk without encryption. Off only for a local mail trap. */
    private boolean tls = true;
    private String username;
    private String password;
    /** Resend's API; the key and the sender are entered in the admin panel. */
    private String resendUrl = "https://api.resend.com";
    /** Brevo's API, the same way. */
    private String brevoUrl = "https://api.brevo.com/v3";
    /** The name people see as the sender. */
    private String fromName = "ChiSetup";

    public boolean configured() {
        return username != null && !username.isBlank() && password != null && !password.isBlank();
    }
}
