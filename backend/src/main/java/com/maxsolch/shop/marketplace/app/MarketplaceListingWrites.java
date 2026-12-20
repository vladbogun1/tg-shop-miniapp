package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.catalog.app.AdminProductDto;
import com.maxsolch.shop.catalog.app.AdminProductsByIds;
import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceError;
import com.maxsolch.shop.marketplace.domain.MarketplaceListing;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.infra.MarketplaceListingRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Links of Rozetka items to our SKUs: create, pause, remove, and remember what Rozetka showed of them. */
@Service
public class MarketplaceListingWrites {

    private final MarketplaceListingRepository listings;
    private final MarketplaceAccountWrites accounts;
    private final AdminProductsByIds products;
    private final AdminAuditService audit;
    private final CurrentActor actor;
    private final Clock clock;

    public MarketplaceListingWrites(MarketplaceListingRepository listings, MarketplaceAccountWrites accounts,
                                    AdminProductsByIds products, AdminAuditService audit, CurrentActor actor,
                                    Clock clock) {
        this.listings = listings;
        this.accounts = accounts;
        this.products = products;
        this.audit = audit;
        this.actor = actor;
        this.clock = clock;
    }

    /** Remembers Rozetka's title, stock and price of the linked items among {@code items}; external id → listing id. */
    @Transactional
    public Map<Long, Long> seen(long accountId, List<RozetkaGateway.Item> items) {
        Map<Long, RozetkaGateway.Item> byId = new HashMap<>();
        items.forEach(i -> byId.put(i.id(), i));
        Map<Long, Long> out = new HashMap<>();
        if (byId.isEmpty()) {
            return out;
        }
        for (MarketplaceListing l : listings.findByAccountIdAndExternalItemIdIn(accountId, byId.keySet())) {
            RozetkaGateway.Item i = byId.get(l.getExternalItemId());
            l.seen(i.name(), i.stock(), i.priceMinor(), clock.instant());
            out.put(l.getExternalItemId(), l.getId());
        }
        return out;
    }

    /**
     * Links a Rozetka item to our product, or to one of its variants: a product with variants is sold by variant,
     * so the variant is required then. One item — one SKU, both ways.
     */
    @Transactional
    public MarketplaceListing link(long externalItemId, String externalTitle, String productId, String variantId) {
        MarketplaceAccount account = accounts.require(MarketplaceAccounts.CHANNEL);
        AdminProductDto product = products.byIds(List.of(productId == null ? "" : productId)).stream().findFirst()
                .orElseThrow(() -> new DomainException.NotFound(MarketplaceError.PRODUCT_NOT_FOUND));
        boolean hasVariants = product.variants() != null && !product.variants().isEmpty();
        String variant = variantId == null || variantId.isBlank() ? null : variantId.trim().toLowerCase();
        if (hasVariants != (variant != null)
                || variant != null && product.variants().stream().noneMatch(v -> variant.equals(v.id()))) {
            throw new DomainException.BadRequest(MarketplaceError.VARIANT_REQUIRED);
        }
        byte[] pid = UuidUtil.toBytes(product.id());
        byte[] vid = variant == null ? null : UuidUtil.toBytes(variant);
        if (listings.findByAccountIdAndExternalItemId(account.getId(), externalItemId).isPresent()) {
            throw new DomainException.Conflict(MarketplaceError.ITEM_ALREADY_LINKED, externalItemId);
        }
        if (listings.findByAccountIdAndSkuKey(account.getId(), MarketplaceListing.skuKey(pid, vid)).isPresent()) {
            throw new DomainException.Conflict(MarketplaceError.SKU_ALREADY_LINKED);
        }
        MarketplaceListing l = listings.save(MarketplaceListing.link(account.getId(), externalItemId, externalTitle,
                pid, vid, actor.isPresent() ? actor.userId() : null));
        audit.record("MARKETPLACE_LINK", "PRODUCT", product.id(),
                "Розетка #" + externalItemId + " ↔ " + product.title() + (variant == null ? "" : " (вариант " + variant + ")"));
        return l;
    }

    @Transactional
    public void pause(long listingId, boolean paused) {
        MarketplaceListing l = require(listingId);
        l.pause(paused);
        audit.record(paused ? "MARKETPLACE_PAUSE" : "MARKETPLACE_RESUME", "PRODUCT",
                UuidUtil.toString(l.getProductId()), "Розетка #" + l.getExternalItemId());
    }

    @Transactional
    public void extraMarkup(long listingId, int bp) {
        MarketplaceListing l = require(listingId);
        if (l.getExtraMarkupBp() == bp) {
            return;
        }
        String was = l.getExtraMarkupBp() / 100.0 + " %";
        l.changeExtraMarkup(bp);
        audit.record("MARKETPLACE_EXTRA_MARKUP", "PRODUCT", UuidUtil.toString(l.getProductId()),
                "Розетка #" + l.getExternalItemId() + ": доплата " + was + " → " + bp / 100.0 + " %");
    }

    @Transactional
    public void unlink(long listingId) {
        MarketplaceListing l = require(listingId);
        listings.delete(l);
        audit.record("MARKETPLACE_UNLINK", "PRODUCT", UuidUtil.toString(l.getProductId()),
                "связь с Розеткой #" + l.getExternalItemId() + " снята");
    }

    private MarketplaceListing require(long listingId) {
        return listings.findById(listingId)
                .orElseThrow(() -> new DomainException.NotFound(MarketplaceError.LISTING_NOT_FOUND));
    }
}
