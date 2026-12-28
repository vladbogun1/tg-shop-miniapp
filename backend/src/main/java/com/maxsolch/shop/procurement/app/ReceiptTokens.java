package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.infra.ReceiptKeyProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * Proof that a person saw exactly this calculation, good for five minutes. Signed: what it stands on includes the purchase price, which
 * could be guessed from a bare fingerprint.
 */
@Component
class ReceiptTokens {

    static final Duration LIFE = Duration.ofMinutes(5);
    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;
    private final Clock clock;

    ReceiptTokens(ReceiptKeyProperties props, Clock clock) {
        String secret = props.getSecurity().getJwtSecret();
        this.key = new SecretKeySpec(("supply-receipt:" + (secret == null ? "" : secret)).getBytes(StandardCharsets.UTF_8), ALGORITHM);
        this.clock = clock;
    }

    String token(String state, Instant expires) {
        return expires.getEpochSecond() + "." + sign(expires.getEpochSecond() + "|" + state);
    }

    boolean good(String token, String state) {
        int dot = token == null ? -1 : token.indexOf('.');
        if (dot < 1 || dot > 12 || !token.substring(0, dot).chars().allMatch(Character::isDigit)) {
            return false;
        }
        Instant expires = Instant.ofEpochSecond(Long.parseLong(token.substring(0, dot)));
        return !clock.instant().isAfter(expires) && MessageDigest.isEqual(token(state, expires).getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    String sign(String text) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
