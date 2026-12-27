package com.maxsolch.shop.mail.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The shop's mailbox ({@code app.mail.*}, environment {@code MAIL_*}). For Gmail the password is an «app password» of
 * the account, not the one a person signs in with. No user name or password = no letters at all.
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
    /** The name people see as the sender. */
    private String fromName = "ChiSetup";

    public boolean configured() {
        return username != null && !username.isBlank() && password != null && !password.isBlank();
    }
}
