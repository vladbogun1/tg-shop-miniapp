package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxResult;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyCount;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplySheet;
import com.maxsolch.shop.procurement.app.SupplyBoxes;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyReceiving;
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

import java.time.Instant;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** A box has come: the blind count, the calculation, the retail prices and the receiving. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/boxes")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyReceivingController {

    /** @param receivedAt null — now */
    public record SupplyBoxRequest(Instant receivedAt) {
    }

    public record SupplyCompareRequest(boolean finishedBox) {
    }

    public record SupplyPostRequest(String token, boolean finishedBox) {
    }

    public record SupplyBoxVoidRequest(String reason) {
    }

    private final SupplyBoxes boxes;
    private final SupplyReceiving receiving;

    public AdminSupplyReceivingController(SupplyBoxes boxes, SupplyReceiving receiving) {
        this.boxes = boxes;
        this.receiving = receiving;
    }

    @PostMapping
    @Operation(summary = "Open a box; when one is being counted, nothing changes — it is in the supply")
    public SupplyMutation open(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody(required = false) SupplyBoxRequest req) {
        return boxes.open(id, key, version, req == null ? null : req.receivedAt());
    }

    @GetMapping("/{box}")
    @Operation(summary = "The blind list of a box that is being counted")
    public SupplySheet sheet(@PathVariable long id, @PathVariable long box) {
        return boxes.sheet(id, box);
    }

    @GetMapping("/{box}/result")
    @Operation(summary = "What the box gave the shop and what was put aside")
    public SupplyBoxResult result(@PathVariable long id, @PathVariable long box) {
        return boxes.result(id, box);
    }

    @PostMapping("/{box}/count")
    @Operation(summary = "The number of one goods; without a number the row is not counted")
    public SupplyMutation count(@PathVariable long id, @PathVariable long box, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyCount req) {
        return boxes.count(id, box, key, version, req);
    }

    @PostMapping("/{box}/compare")
    @Operation(summary = "What the receiving will do; changes nothing")
    public SupplyReceiptPreview compare(@PathVariable long id, @PathVariable long box, @RequestBody SupplyCompareRequest req) {
        return receiving.compare(id, box, req.finishedBox());
    }

    @PostMapping("/{box}/price")
    @Operation(summary = "Agree to the retail price of one goods; the shop changes only with the receiving")
    public SupplyMutation price(@PathVariable long id, @PathVariable long box, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyPriceChoice req) {
        return receiving.confirmPrice(id, box, key, version, req);
    }

    @PostMapping("/{box}/post")
    @Operation(summary = "Put the box on the shelf exactly as it was calculated")
    public SupplyMutation post(@PathVariable long id, @PathVariable long box, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyPostRequest req) {
        return receiving.post(id, box, key, version, req.token(), req.finishedBox());
    }

    @PostMapping("/{box}/void")
    @Operation(summary = "Give up a box that is not received yet")
    public SupplyMutation giveUp(@PathVariable long id, @PathVariable long box, @RequestHeader(value = KEY, required = false) UUID key,
                                 @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyBoxVoidRequest req) {
        return boxes.giveUp(id, box, key, version, req.reason());
    }
}
