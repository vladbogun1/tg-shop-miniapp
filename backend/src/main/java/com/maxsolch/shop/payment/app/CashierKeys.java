package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.Hkdf;
import com.maxsolch.shop.platform.security.SealedText;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * The tokens of the cashiers: the first one's stays in the server's environment, the others are kept encrypted with a
 * key derived from {@code JWT_SECRET}. A token never leaves the server: the admin sees its last characters.
 */
@Slf4j
@Component
class CashierKeys {

    private static final byte[] SALT = "tg-shop-v2/monobank".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO = "cashier-token-aes".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern TOKEN = Pattern.compile("[0-9A-Za-z_\\-]{20,100}");
    private static final int TAIL = 4;

    private final MonobankConnections connections;
    private final SealedText box;

    CashierKeys(MonobankConnections connections, AppProperties props) {
        this.connections = connections;
        this.box = new SealedText(Hkdf.derive(Base64.getDecoder().decode(props.getSecurity().getJwtSecret()), SALT,
                INFO, 32));
    }

    /** What the admin pasted, or a 400 that does not repeat it. */
    static String entered(String raw) {
        String token = raw == null ? "" : raw.replaceAll("\\s", "");
        if (!TOKEN.matcher(token).matches()) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_TOKEN_FORMAT);
        }
        return token;
    }

    /** The cashier's token; null when it has none or it does not open on this server. */
    String open(CashierAccount a) {
        return switch (a.getKeySource()) {
            case CashierAccount.KEY_ENV -> connections.serverToken();
            case CashierAccount.KEY_SEALED -> unseal(a);
            default -> null;
        };
    }

    void seal(CashierAccount a, String token) {
        a.setSealedKey(box.seal(token.getBytes(StandardCharsets.UTF_8), owner(a)));
        a.setKeyTail(tail(token));
        a.setKeySource(CashierAccount.KEY_SEALED);
    }

    static void erase(CashierAccount a) {
        a.setSealedKey(null);
        a.setKeyTail(null);
        a.setKeySource(CashierAccount.KEY_NONE);
    }

    /** The last characters of the token in use, or null. */
    String tail(CashierAccount a) {
        if (!CashierAccount.KEY_ENV.equals(a.getKeySource())) {
            return a.getKeyTail();
        }
        String token = connections.serverToken();
        return token == null ? null : tail(token);
    }

    private static String tail(String token) {
        return token.length() <= TAIL ? null : token.substring(token.length() - TAIL);
    }

    private String unseal(CashierAccount a) {
        try {
            return new String(box.open(a.getSealedKey(), owner(a)), StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            // Not the first cashier instead: the money would silently go to another seller.
            log.warn("The token of cashier {} does not open here (another JWT_SECRET?): enter it again", owner(a));
            return null;
        }
    }

    private static String owner(CashierAccount a) {
        return "cashier:" + UuidUtil.toString(a.getSellerId());
    }
}
