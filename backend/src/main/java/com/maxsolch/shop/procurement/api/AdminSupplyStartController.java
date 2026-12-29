package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyStarting;
import com.maxsolch.shop.procurement.app.SupplyStarting.SupplyWish;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;

/** A supply that begins without pictures, with goods the shop knows. */
@RestController
@RequestMapping("/api/admin/supplies")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyStartController {

    public record SupplyGoodsRequest(List<SupplyWish> goods) {
    }

    private final SupplyStarting starting;

    public AdminSupplyStartController(SupplyStarting starting) {
        this.starting = starting;
    }

    @PostMapping("/goods")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A new draft with these goods of the shop; what they cost is asked in it")
    public SupplyMutation goods(@RequestHeader(value = KEY, required = false) UUID key, @RequestBody SupplyGoodsRequest req) {
        return starting.withGoods(key, req.goods());
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A new draft with the supplier and the goods of this supply; the answer is about the new one")
    public SupplyMutation copy(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key) {
        return starting.copy(id, key);
    }
}
