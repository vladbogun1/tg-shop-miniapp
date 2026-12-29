package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfAction;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfCard;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfPreview;
import com.maxsolch.shop.procurement.app.SupplyShowing;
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

import java.util.List;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** Whether customers see the goods of a supply. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/cards")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyShelfController {

    public record SupplyShelfLook(List<UUID> productIds, SupplyShelfAction action) {
    }

    /** @param queue CLOSE when the preview has choices; {@code reason} — for KEEP_HIDDEN */
    public record SupplyShelfRequest(List<UUID> productIds, SupplyShelfAction action, SupplyQueueAction queue, String reason, String token) {
    }

    private final SupplyShowing showing;

    public AdminSupplyShelfController(SupplyShowing showing) {
        this.showing = showing;
    }

    @GetMapping("/shelf")
    @Operation(summary = "The cards of the supply: shown or not, what is missing, what may be done")
    public List<SupplyShelfCard> cards(@PathVariable long id) {
        return showing.cards(id);
    }

    @PostMapping("/preview")
    @Operation(summary = "What showing or hiding these cards will do")
    public SupplyShelfPreview preview(@PathVariable long id, @RequestBody SupplyShelfLook req) {
        return showing.preview(id, req.productIds(), req.action());
    }

    @PostMapping("/apply")
    @Operation(summary = "Show, hide, show when the goods come, keep hidden — all the chosen cards or none")
    public SupplyMutation apply(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyShelfRequest req) {
        return showing.apply(id, key, version, req.productIds(), req.action(), req.queue(), req.reason(), req.token());
    }
}
