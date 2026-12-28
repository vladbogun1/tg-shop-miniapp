package com.maxsolch.shop.delivery.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Arrays;

/**
 * A Nova Poshta cabinet the shop sends from (V113): its API key, its sender and whether it still works. New waybills
 * are made by the one with {@code creating}; the others go on serving the waybills they made.
 */
@Getter
@Setter
@Entity
@Table(name = "np_accounts")
public class NpAccount {

    /** {@code NOVAPOSHTA_API_KEY} of the server: the key is not in the database. */
    public static final String KEY_ENV = "ENV";
    /** {@code sealedKey}, encrypted. */
    public static final String KEY_SEALED = "SEALED";
    /** Erased. */
    public static final String KEY_NONE = "NONE";

    private static final byte[] FIRST = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};

    @Id
    @Column(name = "id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] id;

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "key_source", nullable = false, length = 8)
    private String keySource;

    @Column(name = "sealed_key", length = 512)
    private String sealedKey;

    /** The last characters of the key: which one it is, for the admin. */
    @Column(name = "key_tail", length = 4)
    private String keyTail;

    @Column(name = "sender_json", columnDefinition = "TEXT")
    private String senderJson;

    /** TRUE or NULL, never FALSE: the unique key lets only one be TRUE. */
    @Column(name = "creating")
    private Boolean creating;

    @Column(name = "closed", nullable = false)
    private boolean closed;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** The cabinet of V113: every waybill made with a key before there were several belongs to it. */
    public static byte[] firstId() {
        return FIRST.clone();
    }

    public static boolean isFirst(byte[] id) {
        return Arrays.equals(FIRST, id);
    }
}
