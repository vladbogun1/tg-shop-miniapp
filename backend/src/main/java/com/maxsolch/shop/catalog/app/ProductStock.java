package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;

/**
 * What the catalog needs from the stock ledger. Declared here, implemented by the inventory module, so that
 * the catalog does not depend on a module built on top of it. The product form never types a stock: units come
 * with a supply or through «Исправить остаток».
 */
public interface ProductStock {

    /**
     * A product gets its first variant: the {@code units} it had without one, with their cost, are that variant's now.
     * The caller holds the product row lock and has flushed the variant.
     */
    void giveToVariant(Product product, ProductVariant variant, int units);
}
