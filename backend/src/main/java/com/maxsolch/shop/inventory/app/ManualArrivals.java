package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.catalog.app.ProductStock.StockRaise;
import com.maxsolch.shop.catalog.app.ProductStock.StockSource;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.domain.ArrivedBatchLines;
import com.maxsolch.shop.inventory.domain.InventoryError;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * «Приход на склад»: units the admin adds by hand always say where they came from, so no unit reaches the shelf
 * without a cost. A fresh purchase ({@code NEW}) or the old stock found ({@code OLD}, sells first) carries the
 * typed cost per unit; {@code BATCH} hangs the units on a line of an arrived batch and they sell at its cost.
 */
@Component
public class ManualArrivals {

    enum Source { NEW, OLD, OTHER, BATCH }

    private final LotLedger ledger;
    private final ArrivedBatchLines batchLines;
    private final AdminAuditService audit;

    public ManualArrivals(LotLedger ledger, ArrivedBatchLines batchLines, AdminAuditService audit) {
        this.ledger = ledger;
        this.batchLines = batchLines;
        this.audit = audit;
    }

    /** Refuses the edit before any lot moves when a raise has no (or a wrong) source. */
    void check(Product p, List<StockRaise> raises) {
        for (StockRaise r : raises) {
            String label = label(p, r);
            StockSource s = r.source();
            if (s == null || s.source() == null || s.source().isBlank()) {
                throw new DomainException.BadRequest(InventoryError.STOCK_SOURCE_REQUIRED, label, r.units());
            }
            Source kind = parse(s.source());
            if (kind == null) {
                throw new DomainException.BadRequest(InventoryError.BAD_STOCK_SOURCE, label);
            }
            if (s.units() == null || s.units() != r.units()) {
                throw new DomainException.Conflict(InventoryError.STOCK_SOURCE_MISMATCH, label,
                        String.valueOf(s.units()), String.valueOf(r.units()));
            }
            if (kind == Source.BATCH) {
                byte[] variantId = r.variant() == null ? null : r.variant().getId();
                boolean known = r.variant() == null || variantId != null; // a variant made by this save has no lines
                if (s.batchItemId() == null || !known
                        || !batchLines.isArrivedLine(s.batchItemId(), p.getId(), variantId)) {
                    throw new DomainException.BadRequest(InventoryError.BAD_STOCK_SOURCE, label);
                }
            } else if (s.purchaseMinor() == null || (kind == Source.OTHER && blank(s.note()))) {
                throw new DomainException.BadRequest(InventoryError.STOCK_SOURCE_REQUIRED, label, r.units());
            } else if (s.purchaseMinor() < 0 || (s.extraMinor() != null && s.extraMinor() < 0)) {
                throw new DomainException.BadRequest(InventoryError.BAD_STOCK_SOURCE, label);
            }
        }
    }

    /** The MANUAL lot a raise of this line made gets the source the admin chose. */
    void apply(Product p, LotLedger.LineChange change, List<StockRaise> raises) {
        StockLot lot = change.added();
        StockRaise r = lot == null ? null : raises.stream()
                .filter(x -> Arrays.equals(x.variant() == null ? null : x.variant().getId(), change.variantId()))
                .findFirst().orElse(null);
        if (r == null) {
            return; // the lots had drifted below the stock: that gap stays without a cost, as before
        }
        StockSource s = r.source();
        Source kind = parse(s.source());
        String what;
        if (kind == Source.BATCH) {
            lot.setKind(StockLot.Kind.BATCH.name());
            lot.setBatchItemId(s.batchItemId());
            what = "из поставки (строка " + s.batchItemId() + ")";
        } else {
            long extra = s.extraMinor() == null ? 0 : s.extraMinor();
            lot.setUnitCostMinor(s.purchaseMinor() + extra);
            lot.setUnitExtraMinor(s.extraMinor());
            if (kind == Source.OLD) {
                lot.setKind(StockLot.Kind.OPENING.name()); // the old stock sells first (StockLot.SALE_ORDER)
            }
            what = switch (kind) {
                case OLD -> "старый остаток, с себестоимостью";
                case OTHER -> "другое, с себестоимостью";
                default -> "новая закупка, с себестоимостью";
            };
        }
        if (!blank(s.note())) {
            what += " · " + s.note().trim();
        }
        ledger.saveLots(List.of(lot));
        // No money in the journal: admins without «Финансы» read it too.
        audit.record("STOCK_ARRIVAL", "PRODUCT", UuidUtil.toString(p.getId()),
                label(p, r) + ": приход +" + lot.getQtyLeft() + " шт, " + what);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String label(Product p, StockRaise r) {
        return r.variant() == null ? p.getTitle() : p.getTitle() + " / " + r.variant().getName();
    }

    private static Source parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Source.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
