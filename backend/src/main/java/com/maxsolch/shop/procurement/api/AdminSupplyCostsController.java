package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostView;
import com.maxsolch.shop.procurement.app.SupplyCosts;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** The delivery and the other expenses of a supply, and what its goods cost with them. */
@RestController
@RequestMapping("/api/admin/supplies/{id}")
@RequiredAdmin
@RequiresFinance
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyCostsController {

    public record SupplyCostRequest(SupplyCostCommand command, String token) {
    }

    private final SupplyCosts costs;

    public AdminSupplyCostsController(SupplyCosts costs) {
        this.costs = costs;
    }

    @GetMapping("/money")
    @Operation(summary = "What was paid and what every unit costs; why the costs are not final yet")
    public SupplyCostView money(@PathVariable long id) {
        return costs.view(id);
    }

    @PostMapping("/costs/preview")
    @Operation(summary = "What a change of the expenses does to the cost of the goods and to the profit of those sold")
    public SupplyCostPreview preview(@PathVariable long id, @RequestBody SupplyCostCommand req) {
        return costs.preview(id, req);
    }

    @PostMapping("/costs")
    @Operation(summary = "Add, change or remove an expense; close the costs or open them again")
    public SupplyMutation apply(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyCostRequest req) {
        return costs.apply(id, key, version, req.command(), req.token());
    }
}
