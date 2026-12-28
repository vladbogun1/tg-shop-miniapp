package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyMerging;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyRegrouped;
import com.maxsolch.shop.procurement.app.SupplySplitting;
import com.maxsolch.shop.procurement.app.SupplyTransferring;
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
import java.util.Map;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** The same purchase laid out differently: its lines divided or given to another supply. What was paid stays the same to the kopeck. */
@RestController
@RequestMapping("/api/admin/supplies/{id}")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyRegroupController {

    /** @param parts how many units go to each part; together — the whole line */
    public record SupplySplitRequest(List<Integer> parts) {
    }

    /** @param targetId null — a new supply */
    public record SupplyTransferRequest(Long targetId, Long targetVersion, List<Long> lineIds) {
    }

    /** @param sourceId the supply the lines were bought with */
    public record SupplyTransferUndoRequest(Long sourceId, Long sourceVersion, List<Long> lineIds) {
    }

    /** @param others the version of each supply that is merged into this one, by its number */
    public record SupplyMergeRequest(Map<Long, Long> others) {
    }

    public record SupplyMergeUndoRequest(long mergedId, Long mergedVersion) {
    }

    private final SupplySplitting splitting;
    private final SupplyTransferring transferring;
    private final SupplyMerging merging;

    public AdminSupplyRegroupController(SupplySplitting splitting, SupplyTransferring transferring, SupplyMerging merging) {
        this.splitting = splitting;
        this.transferring = transferring;
        this.merging = merging;
    }

    @PostMapping("/lines/{line}/split")
    @Operation(summary = "Divide a line into parts; the parts cost exactly what the line does")
    public SupplyMutation split(@PathVariable long id, @PathVariable long line, @RequestHeader(value = KEY, required = false) UUID key,
                                @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplySplitRequest req) {
        return splitting.split(id, key, version, line, req.parts());
    }

    @PostMapping("/lines/{line}/join")
    @Operation(summary = "Put the parts of a line together again; line — any of them")
    public SupplyMutation join(@PathVariable long id, @PathVariable long line, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version) {
        return splitting.join(id, key, version, line);
    }

    @PostMapping("/transfer")
    @Operation(summary = "Some goods come with another supply, an existing or a new one; from a draft — whole orders")
    public SupplyRegrouped transfer(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                    @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyTransferRequest req) {
        return transferring.transfer(id, key, version, req.targetId(), req.targetVersion(), req.lineIds());
    }

    @PostMapping("/transfer/undo")
    @Operation(summary = "The goods go back to the supply they were bought with, while they have not come")
    public SupplyRegrouped transferUndo(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                        @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyTransferUndoRequest req) {
        return transferring.takeBack(id, key, version, req.sourceId(), req.sourceVersion(), req.lineIds());
    }

    @PostMapping("/merge")
    @Operation(summary = "Other supplies become a part of this one, with their orders, pictures and expenses")
    public SupplyRegrouped merge(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                 @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyMergeRequest req) {
        return merging.merge(id, key, version, req.others() == null ? Map.of() : req.others());
    }

    @PostMapping("/merge/undo")
    @Operation(summary = "Take the last merged supply out again")
    public SupplyRegrouped mergeUndo(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                     @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyMergeUndoRequest req) {
        return merging.undo(id, key, version, req.mergedId(), req.mergedVersion());
    }
}
