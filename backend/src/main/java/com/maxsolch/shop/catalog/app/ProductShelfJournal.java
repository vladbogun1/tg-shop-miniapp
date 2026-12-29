package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.catalog.domain.ProductShelved;
import com.maxsolch.shop.platform.tx.OnCommitted;
import org.springframework.stereotype.Component;

/** The history of a product tells who showed it, whichever screen it was done on. */
@Component
class ProductShelfJournal {

    private final AdminAuditService audit;

    ProductShelfJournal(AdminAuditService audit) {
        this.audit = audit;
    }

    @OnCommitted
    void onShelved(ProductShelved e) {
        audit.recordFor(e.adminId(), "PRODUCT_ACTIVE", "PRODUCT", e.productId().toString(), (e.shown() ? "показан" : "скрыт") + ", " + e.why());
    }
}
