package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyCandidates;
import com.maxsolch.shop.procurement.app.SupplyCardDesk;
import com.maxsolch.shop.procurement.app.SupplyCardDesk.CardsCommand;
import com.maxsolch.shop.procurement.app.SupplyMemory;
import com.maxsolch.shop.procurement.app.SupplyMemory.MemoryRevocation;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplySuppliers;
import com.maxsolch.shop.procurement.app.SupplySuppliers.SupplierCard;
import com.maxsolch.shop.procurement.app.SupplySuppliers.SupplierEdit;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCandidate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** Between a supply and the shop: which card a line is, the cards of the new goods, what the words of a supplier mean, the suppliers. */
@RestController
@RequestMapping("/api/admin/supplies")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyCatalogController {

    public record SupplyMemoryRequest(long lineId, String reason) {
    }

    public record SupplySupplierRequest(String name, String note) {
    }

    private final SupplyCandidates candidates;
    private final SupplyCardDesk cards;
    private final SupplyMemory memory;
    private final SupplySuppliers suppliers;

    public AdminSupplyCatalogController(SupplyCandidates candidates, SupplyCardDesk cards, SupplyMemory memory, SupplySuppliers suppliers) {
        this.candidates = candidates;
        this.cards = cards;
        this.memory = memory;
        this.suppliers = suppliers;
    }

    @GetMapping("/{id}/candidates")
    @Operation(summary = "Cards of the shop for a line and what each differs in; hidden and archived ones too. Without a line — any goods by name")
    public List<SupplyCandidate> candidates(@PathVariable long id, @RequestParam(required = false) Long lineId, @RequestParam(required = false) String q) {
        return lineId == null ? candidates.named(q) : candidates.search(id, lineId, q);
    }

    @PostMapping("/{id}/cards/generate")
    @Operation(summary = "Let the AI prepare the new cards, whole or in part; typed values stay")
    public SupplyMutation generate(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                   @RequestHeader(value = VERSION, required = false) Long version, @RequestBody CardsCommand req) {
        return cards.generate(id, key, version, req);
    }

    @PostMapping("/{id}/cards/stop")
    @Operation(summary = "Stop preparing the cards; what was ready before stays")
    public SupplyMutation stop(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody CardsCommand req) {
        return cards.stop(id, key, version, req);
    }

    @PostMapping("/{id}/memory/revoke")
    @Operation(summary = "The words of this line no longer choose the card by themselves; answers with the supplies they were used in")
    public MemoryRevocation revoke(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                   @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyMemoryRequest req) {
        return memory.revoke(id, key, version, req.lineId(), req.reason());
    }

    @GetMapping("/suppliers")
    @Operation(summary = "Suppliers")
    public List<SupplierCard> suppliers(@RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean archived) {
        return suppliers.list(q, archived);
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A new supplier")
    public SupplierCard create(@RequestHeader(value = KEY, required = false) UUID key, @RequestBody SupplySupplierRequest req) {
        return suppliers.create(key, req.name(), req.note());
    }

    @PatchMapping("/suppliers/{id}")
    @Operation(summary = "Rename, note or archive a supplier")
    public SupplierCard change(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key, @RequestBody SupplierEdit req) {
        return suppliers.change(id, key, req);
    }
}
