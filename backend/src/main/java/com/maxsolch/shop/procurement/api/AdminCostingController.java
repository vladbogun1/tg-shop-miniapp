package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.procurement.app.AdminCosting;
import com.maxsolch.shop.procurement.app.CostingDtos.ProductCostDto;
import com.maxsolch.shop.procurement.app.CostingDtos.ReconcileDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * The cost of goods of the stock lots (docs/PREORDERS-PLAN.md §5А), for the main admin and admins with «Финансы»; the money of
 * a supply is in {@link AdminSupplyCostsController}. The margin screens of the same prefix are in
 * {@code finance.api.AdminMarginController}.
 */
@RestController
@RequestMapping("/api/admin/costing")
@RequiredAdmin
@Tag(name = "Admin Costing", description = "FIFO cost of goods, margin")
@SecurityRequirement(name = "bearer-jwt")
public class AdminCostingController {

    private final AdminCosting costing;

    public AdminCostingController(AdminCosting costing) {
        this.costing = costing;
    }

    @GetMapping("/access")
    @Operation(summary = "May the caller see money (the main admin or «Финансы»)")
    public Map<String, Boolean> canSee() {
        return Map.of("finance", costing.canSeeFinance());
    }

    @RequiresFinance
    @GetMapping("/products/{productId}")
    @Operation(summary = "Product lots (FIFO), the cost that sells next and the margin at the current price")
    public ProductCostDto product(@PathVariable String productId) {
        return costing.product(productId);
    }

    @RequiresFinance
    @PostMapping("/reconcile")
    @Operation(summary = "«Выровнять»: lots match the stock of every product again")
    public ReconcileDto reconcile() {
        return costing.reconcile();
    }
}
