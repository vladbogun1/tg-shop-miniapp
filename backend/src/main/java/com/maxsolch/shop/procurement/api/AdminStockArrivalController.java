package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.StockArrivalOptions;
import com.maxsolch.shop.procurement.app.StockArrivalOptions.StockArrivalOptionsDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** «Приход на склад»: what the dialog offers when an admin raises stock by hand. Any admin; money only with «Финансы». */
@RestController
@RequestMapping("/api/admin/stock-arrivals")
@RequiredAdmin
@Tag(name = "Admin Stock Arrivals", description = "Where units added by hand came from")
@SecurityRequirement(name = "bearer-jwt")
public class AdminStockArrivalController {

    private final StockArrivalOptions options;

    public AdminStockArrivalController(StockArrivalOptions options) {
        this.options = options;
    }

    @GetMapping("/{productId}")
    @Operation(summary = "Arrived batch lines, people waiting and (with «Финансы») the last cost of each line")
    public StockArrivalOptionsDto options(@PathVariable String productId) {
        return options.of(productId);
    }
}
