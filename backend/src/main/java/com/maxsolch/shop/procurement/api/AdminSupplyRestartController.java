package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyRestarting;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** The check of a draft begun anew. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/restart")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyRestartController {

    private final SupplyRestarting restarting;

    public AdminSupplyRestartController(SupplyRestarting restarting) {
        this.restarting = restarting;
    }

    @PostMapping
    @Operation(summary = "Take away every answer, edit and line typed by hand; what was read from the pictures stays")
    public SupplyMutation restart(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                  @RequestHeader(value = VERSION, required = false) Long version) {
        return restarting.restart(id, key, version);
    }

    @PostMapping("/undo")
    @Operation(summary = "Bring back the check that was before the last restart, instead of the present one")
    public SupplyMutation back(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version) {
        return restarting.back(id, key, version);
    }
}
