package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.CostingDtos.ProductCostDto;
import com.maxsolch.shop.procurement.app.CostingDtos.ReconcileDto;
import org.springframework.stereotype.Service;


/**
 * What the finance admin does with the stock lots (the «Финансы» right is checked by {@code @RequiresFinance} on the controller): runs
 * the scenario of {@link StockLotCosting} and writes the audit entry. The money of a supply is {@link SupplyCosts}, the margin
 * reports are in {@code finance.app.AdminMargin}. Not {@code @Transactional}: the audit entry is written after the scenario has committed.
 */
@Service
public class AdminCosting {

    private final StockLotCosting lots;
    private final AdminAccess access;
    private final CurrentActor actor;
    private final AdminAuditService audit;

    public AdminCosting(StockLotCosting lots, AdminAccess access, CurrentActor actor, AdminAuditService audit) {
        this.lots = lots;
        this.access = access;
        this.actor = actor;
        this.audit = audit;
    }

    /** May the caller see money (the main admin or «Финансы»). */
    public boolean canSeeFinance() {
        return access.canSeeFinance(actor.userId());
    }

    public ProductCostDto product(String productId) {
        return lots.product(productId);
    }

    public ReconcileDto reconcile() {
        ReconcileDto r = lots.reconcile();
        audit.record("COSTING_RECONCILE", "STOCK", "all", "выровнено ключей: " + r.fixed());
        return r;
    }
}
