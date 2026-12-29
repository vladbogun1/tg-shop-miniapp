package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.NpConnections;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.security.Hkdf;
import com.maxsolch.shop.platform.security.SealedText;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * The API keys of the cabinets at rest. Entered ones are encrypted with a key derived from the JWT secret and tied to
 * their row, so a copy of the database on another server (a stand) cannot use them. Never logged, never sent out.
 */
@Slf4j
@Component
class NpAccountKeys {

    private static final byte[] SALT = "tg-shop-v2/novaposhta".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO = "np-account-key-aes".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern KEY = Pattern.compile("[0-9A-Za-z]{20,100}");
    private static final int TAIL = 4;

    private final NpConnections connections;
    private final SealedText box;

    NpAccountKeys(NpConnections connections, AppProperties props) {
        this.connections = connections;
        this.box = new SealedText(Hkdf.derive(Base64.getDecoder().decode(props.getSecurity().getJwtSecret()), SALT,
                INFO, 32));
    }

    /** What the admin pasted, or a 400 that does not repeat it. */
    static String entered(String raw) {
        String key = raw == null ? "" : raw.replaceAll("\\s", "");
        if (!KEY.matcher(key).matches()) {
            throw NpErrors.bad("Это не похоже на ключ API Новой почты: нужны только буквы и цифры, обычно 32 знака");
        }
        return key;
    }

    /** The cabinet's key; null when it has none or it does not open on this server. */
    String open(NpAccount a) {
        return switch (a.getKeySource()) {
            case NpAccount.KEY_ENV -> connections.serverKey();
            case NpAccount.KEY_SEALED -> unseal(a);
            default -> null;
        };
    }

    void seal(NpAccount a, String key) {
        a.setSealedKey(box.seal(key.getBytes(StandardCharsets.UTF_8), owner(a)));
        a.setKeyTail(tail(key));
        a.setKeySource(NpAccount.KEY_SEALED);
    }

    static void erase(NpAccount a) {
        a.setSealedKey(null);
        a.setKeyTail(null);
        a.setKeySource(NpAccount.KEY_NONE);
    }

    /** The last characters of the key in use, or null. */
    String tail(NpAccount a) {
        String key = NpAccount.KEY_ENV.equals(a.getKeySource()) ? connections.serverKey() : null;
        return key == null ? a.getKeyTail() : tail(key);
    }

    private static String tail(String key) {
        return key.length() <= TAIL ? null : key.substring(key.length() - TAIL);
    }

    private String unseal(NpAccount a) {
        try {
            return new String(box.open(a.getSealedKey(), owner(a)), StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            // Not the server's key instead: waybills would silently go out from another cabinet.
            log.warn("The API key of NP cabinet «{}» does not open here (another JWT_SECRET?): enter it again",
                    a.getName());
            return null;
        }
    }

    private static String owner(NpAccount a) {
        return "np-account:" + UuidUtil.toString(a.getId());
    }
}
