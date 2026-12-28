package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplySplitting;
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

    private final SupplySplitting splitting;

    public AdminSupplyRegroupController(SupplySplitting splitting) {
        this.splitting = splitting;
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
}
