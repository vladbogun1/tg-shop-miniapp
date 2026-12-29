package com.maxsolch.shop.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Arrays;

/** The monobank cashier of a legal seller (V118): its acquiring token and the tax codes of its PRRO. */
@Getter
@Setter
@Entity
@Table(name = "cashiers")
public class CashierAccount {

    /** {@code MONOBANK_TOKEN} of the server: the token is not in the database. */
    public static final String KEY_ENV = "ENV";
    /** {@code sealedKey}, encrypted. */
    public static final String KEY_SEALED = "SEALED";
    /** Erased: the seller's orders cannot be paid online, and its invoices cannot be refunded. */
    public static final String KEY_NONE = "NONE";

    private static final byte[] FIRST = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};

    @Id
    @Column(name = "seller_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] sellerId;

    @Column(name = "key_source", nullable = false, length = 8)
    private String keySource;

    @Column(name = "sealed_key", length = 512)
    private String sealedKey;

    /** The last characters of the token: which one it is, for the admin. */
    @Column(name = "key_tail", length = 4)
    private String keyTail;

    /** Whose token it is by the bank's word: another merchant's token cannot take its place. */
    @Column(name = "merchant_id", length = 64)
    private String merchantId;

    @Column(name = "merchant_name")
    private String merchantName;

    /** Tax rate codes of its PRRO; those of the first one are the setting {@code payment.fiscalTaxCodes}. */
    @Column(name = "tax_codes", nullable = false, length = 64)
    private String taxCodes = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** The cashier every invoice before V118 was issued by, and of the sellers without their own. */
    public static byte[] firstId() {
        return FIRST.clone();
    }

    public static boolean isFirst(byte[] sellerId) {
        return Arrays.equals(FIRST, sellerId);
    }
}
