package com.maxsolch.shop.inventory.app;

import com.maxsolch.shop.catalog.app.ProductStock;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import org.springframework.stereotype.Component;

/** The stock ledger behind the catalog's {@link ProductStock} port. */
@Component
public class CatalogStock implements ProductStock {

    private final LotLedger ledger;

    public CatalogStock(LotLedger ledger) {
        this.ledger = ledger;
    }

    @Override
    public void giveToVariant(Product product, ProductVariant variant, int units) {
        ledger.giveToVariant(product.getId(), variant.getId());
        Stock.overwrite(product, variant, units);
    }
}
