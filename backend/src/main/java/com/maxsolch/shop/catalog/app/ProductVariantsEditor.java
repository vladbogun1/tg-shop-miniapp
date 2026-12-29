package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Edits the variants of a product from the admin form: which there are, their names and order. Their stock is not
 * edited here, so a variant with units on the shelf, or with people waiting for it, cannot be removed.
 */
final class ProductVariantsEditor {

    /**
     * @param removed ids of the variants that are gone
     * @param heir    the first variant of a product that had none: it takes the {@code units} of the product; null — nothing to take
     */
    record Edited(List<byte[]> removed, @Nullable ProductVariant heir, int units) {
        static final Edited NOTHING = new Edited(List.of(), null, 0);
    }

    private ProductVariantsEditor() {
    }

    /**
     * Reconciles variants instead of recreating them.
     *
     * <p>The previous clear + re-insert handed every variant a brand new UUID on each save, which
     * silently broke anything holding the old one: persisted carts in customers' browsers and the
     * {@code order_items.variant_id} of existing orders. Matching is by id when the client sends
     * one, then by name (the admin UI historically sent no ids at all), so existing rows keep their
     * identity either way; only genuinely removed variants are deleted.
     */
    static Edited apply(Product p, ProductUpsertRequest req, ProductQueues queues) {
        if (req.variants() == null) {
            return Edited.NOTHING;
        }
        boolean had = p.hasVariants();
        int loose = p.getStock();
        List<ProductVariant> keep = reconcile(p, req.variants());

        // Anything not matched was removed by the admin (orphanRemoval deletes the rows).
        List<ProductVariant> removed = p.getVariants().stream().filter(v -> !keep.contains(v) && v.getId() != null).toList();
        removed.forEach(v -> checkRemovable(p, v, queues));
        p.getVariants().removeIf(v -> !keep.contains(v));
        List<byte[]> gone = removed.stream().map(ProductVariant::getId).toList();
        if (!had && !keep.isEmpty() && p.getId() != null) {
            if (queues.wanted(p.getId(), null)) {
                throw new DomainException.Conflict(CatalogError.FIRST_VARIANT_HAS_QUEUE, p.getTitle());
            }
            return new Edited(gone, loose == 0 ? null : keep.get(0), loose);
        }
        p.syncStockFromVariants();
        return new Edited(gone, null, 0);
    }

    /** Every incoming variant is an existing row (by id, else by name) or a new one. */
    private static List<ProductVariant> reconcile(Product p, List<ProductUpsertRequest.VariantInput> wanted) {
        Map<String, ProductVariant> byId = new LinkedHashMap<>();
        Map<String, ProductVariant> byName = new LinkedHashMap<>();
        for (ProductVariant v : p.getVariants()) {
            byId.put(UuidUtil.toString(v.getId()), v);
            byName.putIfAbsent(normalized(v.getName()), v);
        }
        List<ProductVariant> keep = new ArrayList<>();
        for (ProductUpsertRequest.VariantInput vi : wanted) {
            if (vi.name() == null || vi.name().isBlank()) {
                continue;
            }
            ProductVariant v = vi.id() == null || vi.id().isBlank() ? null : byId.remove(vi.id().trim());
            if (v != null) {
                byName.remove(normalized(v.getName()));
            } else {
                v = byName.remove(normalized(vi.name()));
                if (v != null) {
                    byId.remove(UuidUtil.toString(v.getId()));
                }
            }
            checkStockUntouched(p.getTitle() + " / " + vi.name().trim(), v == null ? 0 : v.getStock(), vi.stock());
            if (v == null) {
                v = ProductVariant.of(p, null);
                p.getVariants().add(v);
            }
            v.rename(vi.name().trim());
            v.reorder(keep.size());
            keep.add(v);
        }
        return keep;
    }

    private static void checkRemovable(Product p, ProductVariant v, ProductQueues queues) {
        if (v.getStock() != 0) {
            throw new DomainException.Conflict(CatalogError.VARIANT_HAS_STOCK, v.getName(), String.valueOf(v.getStock()));
        }
        if (queues.wanted(p.getId(), v.getId())) {
            throw new DomainException.Conflict(CatalogError.VARIANT_HAS_QUEUE, v.getName());
        }
    }

    /** A page opened before the stock left the form may still send one: another number is refused, not quietly dropped. */
    static void checkStockUntouched(String title, int current, @Nullable Integer sent) {
        if (sent != null && sent != current) {
            throw new DomainException.Conflict(CatalogError.STOCK_NOT_EDITED_HERE, title);
        }
    }

    private static String normalized(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
