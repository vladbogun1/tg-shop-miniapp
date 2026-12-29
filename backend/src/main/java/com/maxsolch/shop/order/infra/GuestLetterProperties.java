package com.maxsolch.shop.order.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** How long a guest's letters wait for what may join them ({@code app.guest-letters.*}): Resend counts every one. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.guest-letters")
public class GuestLetterProperties {

    /** Answers in the chat go out this long after the last of them… */
    private Duration chatPause = Duration.ofMinutes(3);
    /** …and not later than this after the first. */
    private Duration chatLimit = Duration.ofMinutes(10);
    /** «Payment received» waits for the receipt; it came within 4 minutes for every payment of December 2026. */
    private Duration paymentHold = Duration.ofMinutes(5);
}
