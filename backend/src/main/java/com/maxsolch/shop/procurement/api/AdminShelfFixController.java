package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.ShelfFixing;
import com.maxsolch.shop.procurement.app.ShelfFixing.ShelfFixRequest;
import com.maxsolch.shop.procurement.app.ShelfFixing.ShelfFixed;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/products")
@RequiredAdmin
@Tag(name = "Admin Products", description = "Admin product management")
@SecurityRequirement(name = "bearer-jwt")
public class AdminShelfFixController {

    private final ShelfFixing shelf;

    public AdminShelfFixController(ShelfFixing shelf) {
        this.shelf = shelf;
    }

    @PostMapping("/{id}/stock")
    @Operation(summary = "Put the stock right after counting the shelf: units found or gone, with what happened to them. 409 STOCK_CONFLICT when "
            + "the stock is no longer the expected one, 409 UNITS_HELD when the units to take are kept for customers")
    public ShelfFixed fix(@PathVariable UUID id, @RequestBody ShelfFixRequest req) {
        return shelf.fix(id, req);
    }
}
