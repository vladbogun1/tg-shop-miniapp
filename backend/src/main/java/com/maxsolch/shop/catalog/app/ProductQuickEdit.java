package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


/**
 * The price of one product changed from the list, without the whole form: the row is locked, a price that moved since
 * the admin looked is a conflict. The stock is put right by «Исправить остаток», never typed.
 */
@Service
public class ProductQuickEdit {

    private final ProductRepository products;
    private final CatalogDirectory catalogDirectory;

    public ProductQuickEdit(ProductRepository products, CatalogDirectory catalogDirectory) {
        this.products = products;
        this.catalogDirectory = catalogDirectory;
    }

    @Caching(evict = {
            @CacheEvict(value = "products", allEntries = true),
            @CacheEvict(value = "productById", allEntries = true),
            @CacheEvict(value = "catalogSchema", allEntries = true)
    })
    @Transactional
    public AdminProductDto apply(String id, ProductQuickEditRequest req) {
        Product p = products.findByIdForUpdate(toBytes(id))
                .orElseThrow(() -> new DomainException.NotFound(CatalogError.PRODUCT_NOT_FOUND));
        ProductVariantsEditor.checkStockUntouched(p.getTitle(), p.getStock(), req.stock());
        if (req.priceMinor() == null) {
            throw new DomainException.BadRequest(CatalogError.QUICK_EDIT_EMPTY);
        }
        changePrice(p, req.priceMinor(), req.expectedPriceMinor());
        ProductPublishing.syncUnfinished(p);
        return AdminProductDto.of(products.save(p), catalogDirectory.load());
    }

    private static void changePrice(Product p, long price, Long expected) {
        if (expected != null && price != p.getPriceMinor() && expected != p.getPriceMinor()) {
            throw new DomainException.Conflict(CatalogError.PRICE_CONFLICT, p.getTitle(), String.valueOf(expected),
                    String.valueOf(p.getPriceMinor()));
        }
        p.reprice(price);
    }

    private static byte[] toBytes(String id) {
        try {
            return UuidUtil.toBytes(id);
        } catch (IllegalArgumentException e) {
            throw new DomainException.BadRequest(CatalogError.INVALID_ID, id);
        }
    }
}
