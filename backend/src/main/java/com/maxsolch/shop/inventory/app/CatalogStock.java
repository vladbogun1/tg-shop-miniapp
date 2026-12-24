package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.inventory.domain.InventoryError;
import com.maxsolch.shop.catalog.app.ProductStock;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.inventory.domain.StockWriteoff;
import com.maxsolch.shop.audit.app.AdminAuditService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

import static com.maxsolch.shop.platform.util.Texts.trimToNull;

/** The stock ledger behind the catalog's {@link ProductStock} port: FIFO lots and write-offs of hand edits. */
@Component
public class CatalogStock implements ProductStock {


    private final LotLedger ledger;
    private final StockWriteoffs writeoffs;
    private final AdminAuditService audit;
    private final StockHolds holds;
    private final ManualArrivals arrivals;

    public CatalogStock(LotLedger ledger, StockWriteoffs writeoffs, AdminAuditService audit, StockHolds holds,
                        ManualArrivals arrivals) {
        this.ledger = ledger;
        this.writeoffs = writeoffs;
        this.audit = audit;
        this.holds = holds;
        this.arrivals = arrivals;
    }

    @Override
    public void overwrite(Product product, ProductVariant variant, int units) {
        Stock.overwrite(product, variant, units);
    }

    /**
     * The lots follow the typed stock, and the pre-order queue follows the lots: units added by hand go to the
     * people waiting as holds (as after an arrival), units taken by hand give back holds the shelf no longer
     * covers. Every raise is priced by the source the admin chose ({@link ManualArrivals}). The caller holds the
     * product row lock.
     */
    @Override
    public void syncLots(Product product, List<StockRaise> raises) {
        arrivals.check(product, raises);
        for (LotLedger.LineChange c : ledger.syncProduct(product)) {
            ProductVariant variant = c.variantId() == null ? null : product.variant(c.variantId());
            if (c.variantId() != null && variant == null) {
                continue;
            }
            if (c.diff() > 0) {
                arrivals.apply(product, c, raises);
                holds.onStockReturned(product, variant);
            } else {
                holds.onStockTaken(product, variant, variant != null ? variant.getStock() : product.getStock());
            }
        }
    }

    @Override
    public void recordDrops(Product p, List<StockDrop> drops, String rawReason, String rawNote) {
        if (drops.isEmpty()) {
            return;
        }
        StockWriteoff.Reason reason = parseReason(rawReason);
        String note = trimToNull(rawNote);
        if (reason == null) {
            throw new DomainException.BadRequest(InventoryError.STOCK_REASON_REQUIRED);
        }
        if (reason == StockWriteoff.Reason.OTHER && note == null) {
            throw new DomainException.BadRequest(InventoryError.STOCK_REASON_REQUIRED_OTHER);
        }
        String admin = audit.currentAdminName();
        for (StockDrop d : drops) {
            writeoffs.record(p.getId(), d.variantId(),
                    d.variantName() == null ? p.getTitle() : p.getTitle() + " / " + d.variantName(), d.quantity(),
                    reason, note == null ? null : note.length() > 500 ? note.substring(0, 500) : note,
                    null, p.getPriceMinor(), admin);
        }
    }

    static StockWriteoff.Reason parseReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return StockWriteoff.Reason.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
