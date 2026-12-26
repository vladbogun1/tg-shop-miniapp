package com.maxsolch.shop.order.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One change of the goods in an order (V107), append-only. {@link OrderItemHistory} turns the list into what the
 * order page shows. Returns and exchanges are not here: they have their own records.
 */
@Getter
@Entity
@Table(name = "order_item_changes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderItemChange {

    public enum Kind {
        ADDED, REMOVED, REPLACED, QUANTITY,
        /** The customer picked another size of the case prize. */
        VARIANT,
        /** The customer took a promo code instead of the case prize. */
        PRIZE_SWAPPED,
        /** The line came with a merged order ({@code fromOrderId}). */
        MERGED_IN
    }

    /** Who changed it and what they said about it. */
    public record Cause(String adminName, ItemChangeReason reason, boolean customerNotified) {

        public static final Cause CUSTOMER = new Cause(null, null, false);

        public static Cause of(String adminName) {
            return new Cause(adminName, null, false);
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "order_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    private Kind kind;

    @Embedded
    @AttributeOverride(name = "itemId", column = @Column(name = "before_item_id"))
    @AttributeOverride(name = "productId", column = @Column(name = "before_product_id", columnDefinition = "BINARY(16)"))
    @AttributeOverride(name = "variantId", column = @Column(name = "before_variant_id", columnDefinition = "BINARY(16)"))
    @AttributeOverride(name = "title", column = @Column(name = "before_title", length = 255))
    @AttributeOverride(name = "variantName", column = @Column(name = "before_variant_name", length = 128))
    @AttributeOverride(name = "priceMinor", column = @Column(name = "before_price_minor"))
    @AttributeOverride(name = "gift", column = @Column(name = "before_gift"))
    @AttributeOverride(name = "quantity", column = @Column(name = "before_quantity"))
    private ItemSnapshot before;

    @Embedded
    @AttributeOverride(name = "itemId", column = @Column(name = "after_item_id"))
    @AttributeOverride(name = "productId", column = @Column(name = "after_product_id", columnDefinition = "BINARY(16)"))
    @AttributeOverride(name = "variantId", column = @Column(name = "after_variant_id", columnDefinition = "BINARY(16)"))
    @AttributeOverride(name = "title", column = @Column(name = "after_title", length = 255))
    @AttributeOverride(name = "variantName", column = @Column(name = "after_variant_name", length = 128))
    @AttributeOverride(name = "priceMinor", column = @Column(name = "after_price_minor"))
    @AttributeOverride(name = "gift", column = @Column(name = "after_gift"))
    @AttributeOverride(name = "quantity", column = @Column(name = "after_quantity"))
    private ItemSnapshot after;

    /** The line in {@code after} appeared with this change (not units joining a line already there). */
    @Column(name = "new_line", nullable = false)
    private boolean newLine;

    @Column(name = "from_order_id", columnDefinition = "BINARY(16)")
    private byte[] fromOrderId;

    @Column(name = "total_before_minor")
    private Long totalBeforeMinor;

    @Column(name = "total_after_minor")
    private Long totalAfterMinor;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", length = 24)
    private ItemChangeReason reason;

    @Column(name = "customer_notified", nullable = false)
    private boolean customerNotified;

    /** The prize of a case still sealed: the customer never learns what it was. */
    @Column(name = "customer_hidden", nullable = false)
    private boolean customerHidden;

    @Column(name = "admin_name", length = 255)
    private String adminName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Builder
    private OrderItemChange(byte[] orderId, Kind kind, ItemSnapshot before, ItemSnapshot after, boolean newLine,
                            byte[] fromOrderId, Long totalBeforeMinor, Long totalAfterMinor, Cause cause,
                            boolean customerHidden, Instant createdAt) {
        this.orderId = orderId;
        this.kind = kind;
        this.before = before;
        this.after = after;
        this.newLine = newLine;
        this.fromOrderId = fromOrderId;
        this.totalBeforeMinor = totalBeforeMinor;
        this.totalAfterMinor = totalAfterMinor;
        this.adminName = cause.adminName();
        this.reason = cause.reason();
        this.customerNotified = cause.customerNotified();
        this.customerHidden = customerHidden;
        this.createdAt = createdAt;
    }

    /** A removal from before the journal: who and when, the product is unknown. */
    boolean nameless() {
        return kind == Kind.REMOVED && (before == null || before.getTitle() == null);
    }
}
