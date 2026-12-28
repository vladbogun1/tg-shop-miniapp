package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyResolution;
import com.maxsolch.shop.procurement.app.SupplyDiscrepancies;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyTakingBack;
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

/** Things of a received box that did not fit the order, and the way back from a receiving. */
@RestController
@RequestMapping("/api/admin/supplies/{id}")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyDiscrepanciesController {

    /**
     * @param price what the goods will be sold for, {@code token} — of the preview; both only when something goes on the shelf
     */
    public record SupplyResolveRequest(SupplyResolution resolution, SupplyPriceChoice price, String token) {
    }

    public record SupplyDecisionUndoRequest(long box, int decision, String reason) {
    }

    public record SupplyReverseRequest(String reason) {
    }

    private final SupplyDiscrepancies discrepancies;
    private final SupplyTakingBack takingBack;

    public AdminSupplyDiscrepanciesController(SupplyDiscrepancies discrepancies, SupplyTakingBack takingBack) {
        this.discrepancies = discrepancies;
        this.takingBack = takingBack;
    }

    @PostMapping("/discrepancies/preview")
    @Operation(summary = "What a decision about a thing that was put aside will do; without a token — nothing goes on the shelf")
    public SupplyReceiptPreview preview(@PathVariable long id, @RequestBody SupplyResolution req) {
        return discrepancies.preview(id, req);
    }

    @PostMapping("/discrepancies/resolve")
    @Operation(summary = "Decide about a thing that was put aside")
    public SupplyMutation resolve(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                  @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyResolveRequest req) {
        return discrepancies.resolve(id, key, version, req.resolution(), req.price(), req.token());
    }

    @PostMapping("/discrepancies/undo")
    @Operation(summary = "Take one decision back; PRICE_STAYS in warnings — the retail price was decided about since")
    public SupplyMutation undo(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyDecisionUndoRequest req) {
        return takingBack.decision(id, req.box(), req.decision(), key, version, req.reason());
    }

    @PostMapping("/boxes/{box}/reverse")
    @Operation(summary = "Take a received box back while nothing has happened to its units; PRICE_STAYS in warnings as in undo")
    public SupplyMutation reverse(@PathVariable long id, @PathVariable long box, @RequestHeader(value = KEY, required = false) UUID key,
                                  @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyReverseRequest req) {
        return takingBack.box(id, box, key, version, req.reason());
    }
}
