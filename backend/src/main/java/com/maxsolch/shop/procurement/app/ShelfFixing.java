package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.catalog.app.AdminProducts;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.ShelfCount;
import com.maxsolch.shop.inventory.domain.InventoryError;
import com.maxsolch.shop.inventory.domain.StockWriteoff;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.LastKnownCost.Known;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The stock of a card is put right after the shelf was counted. Bought goods come only with a supply; here units are found or gone,
 * never a new number typed over the old one. What a found unit cost is taken from the last known lot and said to nobody.
 */
@Service
public class ShelfFixing {

    private static final int MOST = 9999;
    private static final int LONGEST_NOTE = 500;

    /** What happened to the units. */
    public enum ShelfFix {
        FOUND(null, "нашли на полке"),
        MISSING(StockWriteoff.Reason.INVENTORY, "не хватает"),
        BROKEN(StockWriteoff.Reason.DEFECT, "брак"),
        TAKEN(StockWriteoff.Reason.OTHER, "забрали себе"),
        MIXED_UP(StockWriteoff.Reason.MISSORT, "пересорт"),
        SOLD_ELSEWHERE(StockWriteoff.Reason.SOLD_OFFLINE, "продано вне магазина"),
        OTHER(StockWriteoff.Reason.OTHER, "другое");

        private final StockWriteoff.Reason reason;
        private final String words;

        ShelfFix(StockWriteoff.Reason reason, String words) {
            this.reason = reason;
            this.words = words;
        }
    }

    /**
     * @param variantId     null only for a product without variants
     * @param note          must be there for OTHER
     * @param expectedStock what the person saw: the shelf may have been put right, or sold from, meanwhile
     */
    public record ShelfFixRequest(@Nullable UUID variantId, ShelfFix what, int units, @Nullable String note, int expectedStock) {
    }

    /** @param stock of the line that was put right; @param promised of the found units, given to the people waiting for them */
    public record ShelfFixed(int stock, int promised) {
    }

    private final Products products;
    private final ShelfCount shelf;
    private final LastKnownCost costs;
    private final AdminAuditService audit;
    private final AdminProducts cards;

    public ShelfFixing(Products products, ShelfCount shelf, LastKnownCost costs, AdminAuditService audit, AdminProducts cards) {
        this.products = products;
        this.shelf = shelf;
        this.costs = costs;
        this.audit = audit;
        this.cards = cards;
    }

    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true)})
    @Transactional
    public ShelfFixed fix(UUID productId, ShelfFixRequest req) {
        String note = note(req);
        Product p = products.findByIdForUpdate(UuidUtil.toBytes(productId))
                .orElseThrow(() -> new DomainException.NotFound(ProcurementError.PRODUCT_NOT_FOUND));
        ProductVariant v = variant(p, req.variantId());
        String title = v == null ? p.getTitle() : p.getTitle() + " / " + v.getName();
        int stock = v == null ? p.getStock() : v.getStock();
        if (stock != req.expectedStock()) {
            throw new DomainException.Conflict(CatalogError.STOCK_CONFLICT, title, String.valueOf(req.expectedStock()), String.valueOf(stock))
                    .withDetails(Map.of("stock", stock));
        }
        int promised = 0;
        if (req.what() == ShelfFix.FOUND) {
            Optional<Known> cost = costs.of(p.getId(), v == null ? null : v.getId());
            promised = shelf.found(p, v, req.units(), cost.map(Known::unit).orElse(null), cost.map(Known::extra).orElse(null));
        } else {
            shelf.gone(p, v, req.units(), req.what().reason, written(req.what(), note), audit.currentAdminName());
        }
        products.save(p);
        int now = v == null ? p.getStock() : v.getStock();
        String id = productId.toString();
        audit.record("STOCK_FIX", "PRODUCT", id, title + ": " + req.what().words + ", " + stock + " → " + now + " шт" + (note == null ? "" : " · " + note));
        cards.stockChanged(id);
        return new ShelfFixed(now, promised);
    }

    private static ProductVariant variant(Product p, UUID id) {
        if (id == null) {
            if (p.hasVariants()) {
                throw new DomainException.BadRequest(ProcurementError.VARIANT_REQUIRED, p.getTitle());
            }
            return null;
        }
        ProductVariant v = p.variant(UuidUtil.toBytes(id));
        if (v == null) {
            throw new DomainException.BadRequest(ProcurementError.BAD_VARIANT, p.getTitle());
        }
        return v;
    }

    private static String note(ShelfFixRequest req) {
        if (req.what() == null) {
            throw new DomainException.BadRequest(InventoryError.STOCK_REASON_REQUIRED);
        }
        if (req.units() < 1 || req.units() > MOST) {
            throw new DomainException.BadRequest(InventoryError.BAD_UNITS);
        }
        String note = req.note() == null || req.note().isBlank() ? null : req.note().strip();
        if (note == null && req.what() == ShelfFix.OTHER) {
            throw new DomainException.BadRequest(InventoryError.STOCK_REASON_REQUIRED_OTHER);
        }
        return note == null || note.length() <= LONGEST_NOTE ? note : note.substring(0, LONGEST_NOTE);
    }

    /** «Забрали себе» has no reason of its own in the report, so the note says it. */
    private static String written(ShelfFix what, String note) {
        if (what != ShelfFix.TAKEN) {
            return note;
        }
        String said = note == null ? "Забрали себе" : "Забрали себе: " + note;
        return said.length() <= LONGEST_NOTE ? said : said.substring(0, LONGEST_NOTE);
    }
}
