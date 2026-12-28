package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The cards a supply adds to the catalogue: hidden drafts without a single unit. Unlike the product form it lets a card appear
 * without a category or a price — the goods must not wait for the card; showing it still needs both.
 */
@Service
public class ProcurementCards {

    /**
     * @param categoryId null — to be chosen later
     * @param priceMinor 0 — to be set later
     */
    public record NewCard(String title, String description, String brand, String categoryId, long priceMinor) {
    }

    private final ProductRepository products;
    private final AdminProductService form;
    private final ProductStorefront storefront;
    private final CatalogDirectory directory;

    ProcurementCards(ProductRepository products, AdminProductService form, ProductStorefront storefront, CatalogDirectory directory) {
        this.products = products;
        this.form = form;
        this.storefront = storefront;
        this.directory = directory;
    }

    /** The caller holds {@link NewCardLock} and has looked for the same card under it. */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "catalogSchema", allEntries = true)})
    @Transactional
    public UUID create(NewCard c) {
        String title = c.title().strip();
        if (products.existsByTitle(title)) {
            throw new DomainException.Conflict(CatalogError.PRODUCT_TITLE_TAKEN);
        }
        Product p = new Product();
        p.retitle(title);
        p.redescribe(c.description());
        p.reprice(c.priceMinor());
        p.startAsDraft();
        ProductUpsertRequest rest = new ProductUpsertRequest(title, null, c.priceMinor(), null, null, null, null, null, null, null, null, null, null, null,
                c.categoryId(), null, c.brand(), "NEW", null, null, null);
        storefront.apply(p, rest);
        form.applyCatalog(p, rest, directory.load());
        return UuidUtil.toUuid(products.save(p).getId());
    }

    /**
     * The retail price a person agreed to when the goods came. The old price stays while it is above the new one. The caller holds the
     * lock of the product and tells the site afterwards.
     */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true)})
    @Transactional
    public void price(Product p, long minor) {
        if (p.getPriceMinor() == minor) {
            p.confirmPrice();
        }
        p.reprice(minor);
        if (p.getCompareAtMinor() != null && p.getCompareAtMinor() <= minor) {
            p.markDownFrom(null);
        }
    }

    /** The price as it was before a receiving that is taken back; the lock and the site are the caller's, as in {@link #price}. */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true)})
    @Transactional
    public void priceBack(Product p, long minor, Long compareAtMinor, long version) {
        p.unprice(minor, compareAtMinor, version);
    }

    /**
     * The execution of this name, made when there is none. A product that was sold without variants and still has units cannot get
     * its first one by the way: nobody has said which variant those units are.
     */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true)})
    @Transactional
    public UUID variant(UUID productId, String name) {
        Product p = products.findByIdForUpdate(UuidUtil.toBytes(productId)).orElseThrow(() -> new DomainException.NotFound(CatalogError.PRODUCT_NOT_FOUND));
        String wanted = name.strip();
        List<ProductVariant> all = p.getVariants();
        ProductVariant v = all.stream().filter(x -> x.getName().strip().equalsIgnoreCase(wanted)).findFirst().orElse(null);
        if (v == null) {
            if (all.isEmpty() && p.getStock() != 0) {
                throw new DomainException.Conflict(CatalogError.FIRST_VARIANT_HAS_STOCK, p.getTitle());
            }
            v = ProductVariant.of(p, wanted);
            v.assignId(UuidUtil.randomBytes());
            v.reorder(all.stream().mapToInt(ProductVariant::getSortOrder).max().orElse(-1) + 1);
            all.add(v);
            p.syncStockFromVariants();
            products.save(p);
        }
        return UuidUtil.toUuid(v.getId());
    }
}
