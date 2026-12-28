package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyFixing;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** The end of the check: the order is fixed, or taken back while nothing stands on it. */
@RestController
@RequestMapping("/api/admin/supplies")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyFixController {

    /** @param startBox the goods are here: open a box at once */
    public record SupplyFixRequest(boolean startBox) {
    }

    public record SupplyReopenRequest(String reason) {
    }

    private final SupplyFixing fixing;

    public AdminSupplyFixController(SupplyFixing fixing) {
        this.fixing = fixing;
    }

    @PostMapping("/{id}/fix")
    @Operation(summary = "Fix the checked order: hidden cards for the new goods, the rest is expected; CATALOG_CHANGED in warnings — look again")
    public SupplyMutation fix(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                              @RequestHeader(value = VERSION, required = false) Long version,
                              @RequestBody(required = false) SupplyFixRequest req) {
        return fixing.fix(id, key, version, req != null && req.startBox());
    }

    @PostMapping("/{id}/reopen")
    @Operation(summary = "Take a fixed order back to the check while nothing stands on it")
    public SupplyMutation reopen(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                 @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyReopenRequest req) {
        return fixing.reopen(id, key, version, req.reason());
    }
}
