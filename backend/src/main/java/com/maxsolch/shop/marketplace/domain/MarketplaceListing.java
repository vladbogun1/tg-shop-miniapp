package com.maxsolch.shop.marketplace.domain;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;

/**
 * One marketplace item linked to one SKU of ours (a product, or a variant of it). The owner picks which goods are
 * sold there; a sync only ever touches linked items, never the rest of the store.
 */
@Getter
@Entity
@Table(name = "marketplace_listings")
public class MarketplaceListing {

    public static final String ACTIVE = "ACTIVE";
    public static final String PAUSED = "PAUSED";
    static final int MAX_EXTRA_MARKUP_BP = 10_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private long accountId;

    @Column(name = "external_item_id", nullable = false)
    private long externalItemId;

    @Column(name = "external_title", length = 500)
    private String externalTitle;

    @Column(name = "product_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] productId;

    @Column(name = "variant_id", columnDefinition = "BINARY(16)")
    private byte[] variantId;

    @Column(name = "sku_key", nullable = false, length = 80)
    private String skuKey;

    @Column(name = "status", nullable = false, length = 16)
    private String status = ACTIVE;

    @Column(name = "external_stock")
    private Integer externalStock;

    @Column(name = "external_price_minor")
    private Long externalPriceMinor;

    @Column(name = "external_seen_at")
    private Instant externalSeenAt;

    @Column(name = "extra_markup_bp", nullable = false)
    private int extraMarkupBp;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected MarketplaceListing() {
    }

    public static MarketplaceListing link(long accountId, long externalItemId, String externalTitle,
                                          byte[] productId, byte[] variantId, Long adminId) {
        MarketplaceListing l = new MarketplaceListing();
        l.accountId = accountId;
        l.externalItemId = externalItemId;
        l.externalTitle = clip(externalTitle);
        l.productId = productId;
        l.variantId = variantId;
        l.skuKey = skuKey(productId, variantId);
        l.createdByAdminId = adminId;
        return l;
    }

    /** The normalized key of our SKU: UNIQUE in MySQL lets several NULL variant ids through, this does not. */
    public static String skuKey(byte[] productId, byte[] variantId) {
        return UuidUtil.toString(productId) + ":" + (variantId == null ? "-" : UuidUtil.toString(variantId));
    }

    public boolean active() {
        return ACTIVE.equals(status);
    }

    public void pause(boolean paused) {
        status = paused ? PAUSED : ACTIVE;
    }

    /** The shop's own extra for this item over the site price (after the marketplace's cut). */
    public void changeExtraMarkup(int bp) {
        if (bp < 0 || bp > MAX_EXTRA_MARKUP_BP) {
            throw new DomainException.BadRequest(MarketplaceError.BAD_MARKUP, MAX_EXTRA_MARKUP_BP / 100);
        }
        extraMarkupBp = bp;
    }

    /** What the marketplace showed on the last read: kept for the comparison only, our stock never takes it. */
    public void seen(String title, Integer stock, Long priceMinor, Instant at) {
        if (title != null) {
            externalTitle = clip(title);
        }
        externalStock = stock;
        externalPriceMinor = priceMinor;
        externalSeenAt = at;
    }

    private static String clip(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }
}
