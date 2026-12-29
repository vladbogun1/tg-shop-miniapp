package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.app.SupplyCorrections;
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

/** «Исправить» what was ordered or received already. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/corrections")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyCorrectionsController {

    public record SupplyCorrectionRequest(SupplyCorrection correction, String token) {
    }

    private final SupplyCorrections corrections;

    public AdminSupplyCorrectionsController(SupplyCorrections corrections) {
        this.corrections = corrections;
    }

    @PostMapping("/preview")
    @Operation(summary = "What a correction would change: the goods, their cost and the profit of the sales; nothing is written")
    public SupplyCorrectionPreview preview(@PathVariable long id, @RequestBody SupplyCorrection req) {
        return corrections.preview(id, req);
    }

    @PostMapping
    @Operation(summary = "Correct the purchase price of a line, the rate of an order, how many units or which goods have come")
    public SupplyMutation apply(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyCorrectionRequest req) {
        return corrections.apply(id, key, version, req.correction(), req.token());
    }
}
