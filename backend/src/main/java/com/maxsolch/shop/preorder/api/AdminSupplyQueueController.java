package com.maxsolch.shop.preorder.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.preorder.app.PreorderDtos.SubscriberDto;
import com.maxsolch.shop.preorder.app.SupplyQueue;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Who waits for the goods of a supply. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/queue")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyQueueController {

    public record SupplyQueueRemoval(String reason) {
    }

    private final SupplyQueue queue;

    public AdminSupplyQueueController(SupplyQueue queue) {
        this.queue = queue;
    }

    @GetMapping
    @Operation(summary = "The people waiting for the goods of a supply or of one line, in the order they came")
    public List<SubscriberDto> waiting(@PathVariable long id, @RequestParam(required = false) Long lineId) {
        return queue.waiting(id, lineId);
    }

    @PostMapping("/{place}/remove")
    @Operation(summary = "Take a person off the queue: they are told, the units kept for them go to the next one")
    public SupplyMutation remove(@PathVariable long id, @PathVariable long place, @RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                 @RequestHeader(value = "If-Match", required = false) Long version, @RequestBody SupplyQueueRemoval req) {
        return queue.remove(id, place, key, version, req.reason());
    }
}
