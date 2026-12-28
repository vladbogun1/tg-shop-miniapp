package com.maxsolch.shop.staff.domain;

import com.maxsolch.shop.platform.security.SealedText;

/** The TOTP secrets at rest ({@code admin_users.totp_secret_enc}): {@link SealedText} bound to the admin's id. */
public final class SecretCipher {

    private final SealedText box;

    public SecretCipher(byte[] key32) {
        this.box = new SealedText(key32);
    }

    public String encrypt(byte[] plain, long adminId) {
        return box.seal(plain, owner(adminId));
    }

    /** @throws IllegalStateException when the value was tampered with, belongs to another admin or another key */
    public byte[] decrypt(String stored, long adminId) {
        return box.open(stored, owner(adminId));
    }

    private static String owner(long adminId) {
        return "admin-totp:" + adminId;
    }
}
