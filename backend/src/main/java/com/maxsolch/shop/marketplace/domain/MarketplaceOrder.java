package com.maxsolch.shop.marketplace.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An order of the marketplace store as the shop saw it (V106). At the shadow stage it is a journal only: no order of
 * the shop is created ({@code orderId} stays empty), the lines show which of them are linked to our SKUs.
 */
@Getter
@Entity
@Table(name = "marketplace_orders")
public class MarketplaceOrder {

    static final int MAX_REASON = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private long accountId;

    @Column(name = "external_order_id", nullable = false)
    private long externalOrderId;

    @Column(name = "order_id", columnDefinition = "BINARY(16)")
    private byte[] orderId;

    @Column(name = "external_status", nullable = false)
    private int externalStatus;

    @Column(name = "external_status_group")
    private Integer externalStatusGroup;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    @Column(name = "state", nullable = false, length = 16)
    private String state;

    @Column(name = "conflict_reason", length = MAX_REASON)
    private String conflictReason;

    @Column(name = "snapshot_hash", nullable = false, length = 64)
    private String snapshotHash;

    @Column(name = "external_created_at")
    private LocalDateTime externalCreatedAt;

    @Column(name = "external_updated_at")
    private LocalDateTime externalUpdatedAt;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "marketplace_order_id", nullable = false)
    @OrderBy("id")
    private List<MarketplaceOrderItem> items = new ArrayList<>();

    protected MarketplaceOrder() {
    }

    public static MarketplaceOrder seen(long accountId, long externalOrderId, Instant at) {
        MarketplaceOrder o = new MarketplaceOrder();
        o.accountId = accountId;
        o.externalOrderId = externalOrderId;
        o.firstSeenAt = at;
        return o;
    }

    public List<MarketplaceOrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    /** True when the snapshot differs from the stored one and was taken (status, lines and the review are replaced). */
    public boolean take(RozetkaGateway.Order order, ShadowReview review, Instant at) {
        lastSeenAt = at;
        if (review.hash().equals(snapshotHash)) {
            return false;
        }
        externalStatus = order.status();
        externalStatusGroup = order.statusGroup();
        totalMinor = order.totalMinor();
        externalCreatedAt = order.created();
        externalUpdatedAt = order.changed();
        state = review.state();
        conflictReason = review.reason() == null || review.reason().length() <= MAX_REASON ? review.reason()
                : review.reason().substring(0, MAX_REASON);
        snapshotHash = review.hash();
        mergeLines(review.lines());
        return true;
    }

    /**
     * Lines are matched by the marketplace's purchase id and updated in place: Hibernate inserts new rows before it
     * deletes orphans, so clearing and re-adding the same purchase would hit the unique key.
     */
    private void mergeLines(List<ShadowReview.Line> lines) {
        Map<Long, ShadowReview.Line> byPurchase = new LinkedHashMap<>();
        for (ShadowReview.Line line : lines) {
            byPurchase.put(line.purchase().id(), line);
        }
        items.removeIf(i -> !byPurchase.containsKey(i.getExternalPurchaseId()));
        for (MarketplaceOrderItem i : items) {
            i.refresh(byPurchase.remove(i.getExternalPurchaseId()));
        }
        for (ShadowReview.Line line : byPurchase.values()) {
            items.add(MarketplaceOrderItem.of(line));
        }
    }
}
