package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.procurement.app.SupplyOldStock;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldGoods;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPrice;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPricesDone;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPricesPreview;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;

/** What the goods that came by no supply were bought for. */
@RestController
@RequestMapping("/api/admin/supplies/opening")
@RequiredAdmin
@RequiresFinance
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyOldStockController {

    public record SupplyOldPricesAsked(List<SupplyOldPrice> prices) {
    }

    public record SupplyOldPricesRequest(List<SupplyOldPrice> prices, String reason, String token) {
    }

    private final SupplyOldStock stock;

    public AdminSupplyOldStockController(SupplyOldStock stock) {
        this.stock = stock;
    }

    @GetMapping
    @Operation(summary = "Goods on the shelf that came by no supply, by their purchase price")
    public List<SupplyOldGoods> all() {
        return stock.all();
    }

    @PostMapping("/preview")
    @Operation(summary = "What these purchase prices do to the profit of the units already sold")
    public SupplyOldPricesPreview preview(@RequestBody SupplyOldPricesAsked req) {
        return stock.preview(req.prices());
    }

    @PostMapping("/apply")
    @Operation(summary = "Write the purchase prices down, all or none")
    public SupplyOldPricesDone apply(@RequestHeader(value = KEY, required = false) UUID key, @RequestBody SupplyOldPricesRequest req) {
        return stock.apply(key, req.prices(), req.reason(), req.token());
    }
}
