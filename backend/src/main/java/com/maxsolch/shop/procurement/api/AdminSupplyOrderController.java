package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyCancelPreview;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyCancelling;
import com.maxsolch.shop.procurement.app.SupplyDelivery;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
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

/** A fixed order on its way: where it is, and what of it will not come. */
@RestController
@RequestMapping("/api/admin/supplies/{id}")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyOrderController {

    /** @param shipment the whole of it; what is left out is no longer known */
    public record SupplyTransportRequest(Supply.Transport status, SupplyShipment shipment) {
    }

    /** @param lineIds empty or null — everything that has not come */
    public record SupplyCancelLook(List<Long> lineIds) {
    }

    public record SupplyCancelRequest(List<Long> lineIds, SupplyQueueAction queue, boolean lost, String reason, String token) {
    }

    /** @param closing the number of the closing; null — the whole supply was cancelled */
    public record SupplyCancelUndo(Integer closing) {
    }

    private final SupplyDelivery delivery;
    private final SupplyCancelling cancelling;

    public AdminSupplyOrderController(SupplyDelivery delivery, SupplyCancelling cancelling) {
        this.delivery = delivery;
        this.cancelling = cancelling;
    }

    @PostMapping("/transport")
    @Operation(summary = "Where the goods are, who brings them and when; customers see the term")
    public SupplyMutation transport(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                    @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyTransportRequest req) {
        return delivery.set(id, key, version, req.status(), req.shipment());
    }

    @PostMapping("/cancel/preview")
    @Operation(summary = "What giving up the order or some of its lines will do")
    public SupplyCancelPreview preview(@PathVariable long id, @RequestBody SupplyCancelLook req) {
        return cancelling.preview(id, all(req.lineIds()));
    }

    @PostMapping("/cancel")
    @Operation(summary = "Give up the order or the lines that will not come; EXPENSES_STAY in warnings — the delivery was already paid for")
    public SupplyMutation cancel(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                 @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyCancelRequest req) {
        return cancelling.cancel(id, key, version, all(req.lineIds()), req.queue(), req.lost(), req.reason(), req.token());
    }

    @PostMapping("/cancel/undo")
    @Operation(summary = "Expect the goods again")
    public SupplyMutation undo(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyCancelUndo req) {
        return cancelling.restore(id, key, version, req.closing());
    }

    private static List<Long> all(List<Long> lineIds) {
        return lineIds == null ? List.of() : lineIds.stream().filter(java.util.Objects::nonNull).distinct().sorted().toList();
    }
}
