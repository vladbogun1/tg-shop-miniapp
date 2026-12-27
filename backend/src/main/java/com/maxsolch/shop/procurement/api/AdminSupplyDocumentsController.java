package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.procurement.app.SupplyComparing;
import com.maxsolch.shop.procurement.app.SupplyDocuments;
import com.maxsolch.shop.procurement.app.SupplyDocuments.Original;
import com.maxsolch.shop.procurement.app.SupplyDocuments.ReadingCommand;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyComparison;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** The pictures of a supply and their reading. */
@RestController
@RequestMapping("/api/admin/supplies/{id}")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyDocumentsController {

    public record SupplyPicturesRequest(List<Long> fileIds) {
    }

    private final SupplyDocuments documents;
    private final SupplyComparing comparing;

    public AdminSupplyDocumentsController(SupplyDocuments documents, SupplyComparing comparing) {
        this.documents = documents;
        this.comparing = comparing;
    }

    @PostMapping("/documents")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Add pictures; they are read in the background")
    public SupplyMutation add(@PathVariable long id, @RequestHeader(value = AdminSuppliesController.KEY, required = false) UUID key,
                              @RequestHeader(value = AdminSuppliesController.VERSION, required = false) Long version,
                              @RequestBody SupplyPicturesRequest req) {
        return documents.add(id, key, version, req.fileIds());
    }

    @PostMapping("/reading")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Read the pictures again, stop the reading, take the newer one or keep the former")
    public SupplyMutation read(@PathVariable long id, @RequestHeader(value = AdminSuppliesController.KEY, required = false) UUID key,
                               @RequestHeader(value = AdminSuppliesController.VERSION, required = false) Long version,
                               @RequestBody ReadingCommand req) {
        return documents.read(id, key, version, req);
    }

    @GetMapping("/documents/{documentId}/comparison")
    @Operation(summary = "What the newer reading would change")
    public SupplyComparison compare(@PathVariable long id, @PathVariable long documentId) {
        return comparing.compare(id, documentId);
    }

    @RequiresFinance
    @GetMapping("/documents/{documentId}/image/{fileId}")
    @Operation(summary = "The original picture, the right way up; size — of its longer side")
    public ResponseEntity<byte[]> image(@PathVariable long id, @PathVariable long documentId, @PathVariable long fileId,
                                        @RequestParam(defaultValue = "1600") int size) {
        Original o = documents.original(id, documentId, fileId, size);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(o.mime())).cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(o.bytes());
    }
}
