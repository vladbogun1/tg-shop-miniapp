package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.domain.InventoryError;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.inventory.domain.StockWriteoff;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * The shelf holds another number of units than the shop thinks. Nothing was bought and nothing was sold: units are found, or they are
 * gone and written off. Within the caller's transaction, the product row is locked.
 */
@Component
public class ShelfCount {

    private final LotLedger lots;
    private final StockHolds holds;
    private final StockWriteoffs writeoffs;

    public ShelfCount(LotLedger lots, StockHolds holds, StockWriteoffs writeoffs) {
        this.lots = lots;
        this.holds = holds;
        this.writeoffs = writeoffs;
    }

    /**
     * @param cost  a unit of the last known lot, null — unknown; {@code extra} — the delivery inside it
     * @return how many of the units went to the people waiting for them
     */
    public int found(Product product, ProductVariant variant, int units, Long cost, Long extra) {
        int before = held(product, variant);
        Stock.overwrite(product, variant, stock(product, variant) + units);
        lots.found(product.getId(), id(variant), units, cost, extra);
        holds.onStockReturned(product, variant);
        return held(product, variant) - before;
    }

    /** Units kept for customers are not taken: whoever counts the shelf does not decide who is left without goods. */
    public void gone(Product product, ProductVariant variant, int units, StockWriteoff.Reason reason, String note, String admin) {
        String title = variant == null ? product.getTitle() : product.getTitle() + " / " + variant.getName();
        int stock = stock(product, variant);
        if (stock < units) {
            throw new DomainException.Conflict(InventoryError.OUT_OF_STOCK, title, Math.max(0, stock));
        }
        int free = Math.max(0, stock - held(product, variant));
        if (free < units) {
            throw new DomainException.Conflict(InventoryError.UNITS_HELD, title, stock, free).withDetails(Map.of("free", free));
        }
        Stock.overwrite(product, variant, stock - units);
        lots.take(product.getId(), id(variant), units, null);
        writeoffs.record(product.getId(), id(variant), title, units, reason, note, null, product.getPriceMinor(), admin);
    }

    private int held(Product product, ProductVariant variant) {
        return holds.heldForOthers(product.getId(), id(variant), null);
    }

    private static int stock(Product product, ProductVariant variant) {
        return variant == null ? product.getStock() : variant.getStock();
    }

    private static byte[] id(ProductVariant variant) {
        return variant == null ? null : variant.getId();
    }
}
