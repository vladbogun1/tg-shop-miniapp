package com.maxsolch.shop.finance.api;

import com.maxsolch.shop.finance.app.SupplySales;
import com.maxsolch.shop.finance.app.SupplySales.SupplySalesView;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The sales of a supply; the rest of it is in {@code procurement.api}, which does not know the margin. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/sales")
@RequiredAdmin
@RequiresFinance
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplySalesController {

    private final SupplySales sales;

    public AdminSupplySalesController(SupplySales sales) {
        this.sales = sales;
    }

    @GetMapping
    @Operation(summary = "What was sold of the supply and what it brought, the last sale first")
    public SupplySalesView sales(@PathVariable long id) {
        return sales.of(id);
    }
}
