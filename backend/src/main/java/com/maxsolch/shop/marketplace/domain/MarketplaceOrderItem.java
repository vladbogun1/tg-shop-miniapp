package com.maxsolch.shop.marketplace.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

/** A line (purchase) of a marketplace order; {@code listingId} empty = the item is not linked to a SKU of ours. */
@Getter
@Entity
@Table(name = "marketplace_order_items")
public class MarketplaceOrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "external_purchase_id", nullable = false)
    private long externalPurchaseId;

    @Column(name = "external_item_id", nullable = false)
    private long externalItemId;

    @Column(name = "title", length = 500)
    private String title;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "price_minor", nullable = false)
    private long priceMinor;

    @Column(name = "listing_id")
    private Long listingId;

    @Column(name = "order_item_id", columnDefinition = "BINARY(16)")
    private byte[] orderItemId;

    protected MarketplaceOrderItem() {
    }

    static MarketplaceOrderItem of(ShadowReview.Line line) {
        MarketplaceOrderItem i = new MarketplaceOrderItem();
        i.externalPurchaseId = line.purchase().id();
        i.refresh(line);
        return i;
    }

    /** The same purchase seen again: everything but its id may have changed. */
    void refresh(ShadowReview.Line line) {
        RozetkaGateway.Purchase p = line.purchase();
        externalItemId = p.itemId();
        title = p.name() == null || p.name().length() <= 500 ? p.name() : p.name().substring(0, 500);
        quantity = p.quantity();
        priceMinor = p.priceMinor();
        listingId = line.listingId();
    }
}
