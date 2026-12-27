package com.maxsolch.shop.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

/**
 * The contact of a customer who ordered without signing in (V113). {@code linkVersion} is part of every link and
 * session of the order: raising it closes all of them at once. The columns not mapped here (wrong answers, the time
 * of the last letter) belong to {@code GuestOrderStore}, which counts them atomically.
 */
@Getter
@Entity
@DynamicUpdate
@Table(name = "order_guests")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderGuest {

    private static final int PHONE_DIGITS = 9;
    private static final int PROOF_DIGITS = 4;

    @Id
    @Column(name = "order_id", columnDefinition = "BINARY(16)")
    private byte[] orderId;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "link_version", nullable = false)
    private int linkVersion;

    /** The key of the checkout attempt, hashed; null for the replacement order of an exchange. */
    @Column(name = "idem_key_hash", columnDefinition = "BINARY(32)")
    private byte[] idemKeyHash;

    @Column(name = "phone_key", nullable = false, length = 16)
    private String phoneKey;

    @Column(name = "ip_hash", columnDefinition = "BINARY(32)")
    private byte[] ipHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public OrderGuest(Order order, String email, byte[] idemKeyHash, byte[] ipHash, Instant now) {
        this.orderId = order.getId();
        this.email = email;
        this.linkVersion = 1;
        this.idemKeyHash = idemKeyHash;
        this.phoneKey = phoneKey(order.getPhone());
        this.ipHash = ipHash;
        this.createdAt = now;
    }

    /** Another address: whoever has the old letters loses the order. */
    public void changeEmail(String address) {
        email = address;
        closeLinks();
    }

    public void closeLinks() {
        linkVersion++;
    }

    /** The last 9 digits: +380 67…, 067… and 67… are one number. Shorter input is returned as it is. */
    public static String phoneKey(String phone) {
        String d = digits(phone);
        return d.length() <= PHONE_DIGITS ? d : d.substring(d.length() - PHONE_DIGITS);
    }

    /** A Ukrainian number, with or without the country code. */
    public static boolean isPhone(String phone) {
        return digits(phone).matches("(380|0)?[1-9][0-9]{8}");
    }

    /** Whether {@code answer} is the end of the order's phone: a letter sent to a stranger does not open the order. */
    public static boolean knowsPhone(Order order, String answer) {
        String d = digits(order.getPhone());
        return answer != null && d.length() >= PROOF_DIGITS
                && d.substring(d.length() - PROOF_DIGITS).equals(answer.trim());
    }

    private static String digits(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }
}
