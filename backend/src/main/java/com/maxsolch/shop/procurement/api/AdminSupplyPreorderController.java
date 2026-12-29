package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyPreorder;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderPreview;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderTerms;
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

/** Orders for the goods of a supply before they come. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/preorder")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyPreorderController {

    public record SupplyPreorderChoice(SupplyPreorderTerms terms, String token) {
    }

    private final SupplyPreorder preorder;

    public AdminSupplyPreorderController(SupplyPreorder preorder) {
        this.preorder = preorder;
    }

    @PostMapping("/preview")
    @Operation(summary = "Which goods customers could order and what is in the way")
    public SupplyPreorderPreview preview(@PathVariable long id, @RequestBody SupplyPreorderTerms req) {
        return preorder.preview(id, req);
    }

    @PostMapping
    @Operation(summary = "Open or close pre-orders; the people already waiting stay")
    public SupplyMutation set(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                              @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyPreorderChoice req) {
        return preorder.set(id, key, version, req.terms(), req.token());
    }
}
