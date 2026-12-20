package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.CredentialCipher;
import com.maxsolch.shop.marketplace.domain.MarketplaceError;
import com.maxsolch.shop.marketplace.infra.MarketplaceProperties;
import com.maxsolch.shop.platform.error.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.Optional;

/**
 * The cipher of the marketplace passwords, from {@code MARKETPLACE_MASTER_KEY} only. A blank key is normal on demo
 * and local stands: the shop starts, and only saving or using a password refuses. A key that is set but malformed
 * stops the start (a typo must not silently turn the sync off).
 */
@Slf4j
@Component
public class MarketplaceKeys {

    private final CredentialCipher cipher;
    private final boolean httpEnabled;

    public MarketplaceKeys(MarketplaceProperties props) {
        this.cipher = parse(props.getMasterKey());
        this.httpEnabled = props.getRozetka().isHttpEnabled();
        if (cipher == null && httpEnabled) {
            log.warn("ROZETKA_HTTP_ENABLED=true, но MARKETPLACE_MASTER_KEY не задан: пароль Розетки не сохранить и не прочитать");
        }
    }

    static CredentialCipher parse(String configured) {
        if (configured == null || configured.isBlank()) {
            return null;
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MARKETPLACE_MASTER_KEY is not valid base64 (openssl rand -base64 32)", e);
        }
        if (key.length != 32) {
            throw new IllegalStateException("MARKETPLACE_MASTER_KEY must decode to 32 bytes, got " + key.length);
        }
        return new CredentialCipher(key);
    }

    public boolean keySet() {
        return cipher != null;
    }

    /** Real calls to marketplaces are allowed on this server ({@code ROZETKA_HTTP_ENABLED}). */
    public boolean httpEnabled() {
        return httpEnabled;
    }

    public CredentialCipher require() {
        return Optional.ofNullable(cipher)
                .orElseThrow(() -> new DomainException.Unavailable(MarketplaceError.NO_MASTER_KEY));
    }
}
