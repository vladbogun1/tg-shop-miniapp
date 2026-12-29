package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.Supplies;
import com.maxsolch.shop.procurement.app.SupplyEdits;
import com.maxsolch.shop.procurement.app.SupplyEdits.AnswerCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyHistory;
import com.maxsolch.shop.procurement.app.SupplyList;
import com.maxsolch.shop.procurement.app.SupplyList.SupplyFilter;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyQueries;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAddress;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyHistoryPage;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPageView;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyGroup;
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

/**
 * The supplies: from the pictures of an order to the goods in the shop. Every change carries {@code Idempotency-Key} (a repeat
 * answers the same and does nothing) and {@code If-Match} — the version the person sees.
 */
@RestController
@RequestMapping("/api/admin/supplies")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSuppliesController {

    static final String KEY = "Idempotency-Key";
    static final String VERSION = "If-Match";

    /** Either the pictures or the first line typed by hand. */
    public record SupplyCreateRequest(List<Long> fileIds, NewLine firstLine) {
    }

    public record SupplyUndoRequest(long eventId) {
    }

    public enum SupplyBin { DELETE, RESTORE }

    public record SupplyBinRequest(SupplyBin action) {
    }

    private final Supplies supplies;
    private final SupplyEdits edits;
    private final SupplyList list;
    private final SupplyQueries queries;
    private final SupplyHistory history;

    public AdminSuppliesController(Supplies supplies, SupplyEdits edits, SupplyList list, SupplyQueries queries, SupplyHistory history) {
        this.supplies = supplies;
        this.edits = edits;
        this.list = list;
        this.queries = queries;
        this.history = history;
    }

    @GetMapping
    @Operation(summary = "Supplies, the newest first")
    public SupplyPageView list(@RequestParam(required = false) String q, @RequestParam(required = false) SupplyGroup group,
                               @RequestParam(required = false) Long supplier, @RequestParam(required = false) String cursor,
                               @RequestParam(required = false) Integer limit) {
        return list.page(new SupplyFilter(q, group, supplier, cursor, limit));
    }

    @GetMapping("/resolve")
    @Operation(summary = "The supply an address of the former screens leads to")
    public SupplyAddress resolve(@RequestParam(required = false) Long draftId, @RequestParam(required = false) Long batchId) {
        return list.resolve(draftId, batchId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A new supply; the same set of pictures answers with the supply that has them (changed = false)")
    public SupplyMutation create(@RequestHeader(value = KEY, required = false) UUID key, @RequestBody SupplyCreateRequest req) {
        return req.firstLine() != null ? supplies.byHand(key, req.firstLine()) : supplies.fromPictures(key, req.fileIds());
    }

    @GetMapping("/{id}")
    @Operation(summary = "The whole supply; what we pay only with the finance right")
    public SupplyView one(@PathVariable long id) {
        return queries.one(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Change one field")
    public SupplyMutation edit(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody EditCommand req) {
        return edits.edit(id, key, version, req);
    }

    @PostMapping("/{id}/answers")
    @Operation(summary = "Answer a question")
    public SupplyMutation answer(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                 @RequestHeader(value = VERSION, required = false) Long version, @RequestBody AnswerCommand req) {
        return edits.answer(id, key, version, req);
    }

    @PostMapping("/{id}/answers/again")
    @Operation(summary = "Ask again what was put aside")
    public SupplyMutation askAgain(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                   @RequestHeader(value = VERSION, required = false) Long version) {
        return edits.askAgain(id, key, version);
    }

    @PostMapping("/{id}/lines")
    @Operation(summary = "Add a line by hand")
    public SupplyMutation addLine(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                  @RequestHeader(value = VERSION, required = false) Long version, @RequestBody NewLine req) {
        return edits.addLine(id, key, version, req);
    }

    @PostMapping("/{id}/undo")
    @Operation(summary = "Take back what an event of the history did")
    public SupplyMutation undo(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                               @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyUndoRequest req) {
        return edits.undo(id, key, version, req.eventId());
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Delete a draft, or bring it back within 30 days")
    public SupplyMutation archive(@PathVariable long id, @RequestHeader(value = KEY, required = false) UUID key,
                                  @RequestHeader(value = VERSION, required = false) Long version, @RequestBody SupplyBinRequest req) {
        return req.action() == SupplyBin.RESTORE ? supplies.restore(id, key, version) : supplies.delete(id, key, version);
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Who did what, the newest first")
    public SupplyHistoryPage history(@PathVariable long id, @RequestParam(required = false) String cursor) {
        return history.page(id, cursor);
    }
}
