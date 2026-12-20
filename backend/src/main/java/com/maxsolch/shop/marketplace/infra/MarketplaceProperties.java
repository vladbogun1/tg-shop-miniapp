package com.maxsolch.shop.marketplace.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * What the marketplace module reads of {@code app.marketplace.*}.
 *
 * <p>Two switches live in the environment, not in the database, because demo and local stands run on a copy of the
 * production database: the copied account row says "connected, mode SHADOW", and only these keep such a stand
 * silent. {@code MARKETPLACE_MASTER_KEY} exists only in the production {@code .env}; without it no password can be
 * read. {@code ROZETKA_HTTP_ENABLED} is false by default: no request leaves the server until it is set.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.marketplace")
public class MarketplaceProperties {

    /** base64 of 32 bytes ({@code openssl rand -base64 32}); blank = passwords cannot be saved or used. */
    private String masterKey;

    private Rozetka rozetka = new Rozetka();

    @Getter
    @Setter
    public static class Rozetka {
        private boolean httpEnabled;
        private String apiUrl = "https://api-seller.rozetka.com.ua";
        private int timeoutSeconds = 20;
        /** Orders poll; the job does nothing while the account is OFF. */
        private String pollCron = "0 */2 * * * *";
        /** How far before the cursor each poll reads again (orders changed while the previous page was read). */
        private int pollOverlapMinutes = 10;
    }
}
