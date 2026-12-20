package com.maxsolch.shop.marketplace.domain;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM for the marketplace passwords at rest ({@code marketplace_accounts.password_enc}).
 *
 * <p>Stored form: {@code v1:} + base64(12-byte random IV ‖ ciphertext ‖ 16-byte tag); the prefix is the key version,
 * so a rotated key can be told apart later. The channel and the account id are the associated data: a value copied
 * into another account's row does not decrypt. The key comes only from {@code MARKETPLACE_MASTER_KEY}, never derived
 * from another secret of the shop: a database copy on a stand without that key holds nothing usable.
 *
 * <p>Deliberately not {@code staff.domain.SecretCipher}: that one is bound to the admin 2FA (its associated data and
 * key fallback), and the two must not share a key.
 */
public final class CredentialCipher {

    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    public CredentialCipher(byte[] key32) {
        if (key32 == null || key32.length != 32) {
            throw new IllegalArgumentException("AES-256 key must be 32 bytes");
        }
        this.key = new SecretKeySpec(key32, "AES");
    }

    public String encrypt(String plain, String channel, long accountId) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad(channel, accountId));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    /** @throws IllegalStateException when the value was tampered with, belongs to another account or another key */
    public String decrypt(String stored, String channel, long accountId) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            throw new IllegalStateException("unknown credential format");
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (all.length <= IV_BYTES) {
                throw new IllegalStateException("credential too short");
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            c.updateAAD(aad(channel, accountId));
            return new String(c.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("cannot decrypt the marketplace password (wrong MARKETPLACE_MASTER_KEY?)", e);
        }
    }

    private static byte[] aad(String channel, long accountId) {
        return ("marketplace:" + channel + ":" + accountId).getBytes(StandardCharsets.US_ASCII);
    }
}
