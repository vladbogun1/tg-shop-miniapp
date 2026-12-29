package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.procurement.app.SupplyExpenseFiles;
import com.maxsolch.shop.procurement.app.SupplyExpenseFiles.ExpensePaper;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.maxsolch.shop.procurement.api.AdminSuppliesController.KEY;
import static com.maxsolch.shop.procurement.api.AdminSuppliesController.VERSION;

/** The documents of an expense: a photo or a PDF of the bill. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/expenses/{expense}/files")
@RequiredAdmin
@RequiresFinance
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyExpenseFilesController {

    private final SupplyExpenseFiles files;

    public AdminSupplyExpenseFilesController(SupplyExpenseFiles files) {
        this.files = files;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Attach a photo or a PDF of the bill")
    public SupplyMutation add(@PathVariable long id, @PathVariable long expense, @RequestHeader(value = KEY, required = false) UUID key,
                              @RequestHeader(value = VERSION, required = false) Long version, @RequestParam("file") MultipartFile file) {
        return files.add(id, expense, key, version, UploadedFile.of(file));
    }

    @GetMapping("/{file}")
    @Operation(summary = "The bytes of the document")
    public ResponseEntity<InputStreamResource> read(@PathVariable long id, @PathVariable long expense, @PathVariable long file) {
        ExpensePaper p = files.read(id, expense, file);
        return ResponseEntity.ok()
                .contentType(type(p.contentType()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(p.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(p.stream()));
    }

    @DeleteMapping("/{file}")
    @Operation(summary = "Remove a document while the costs are open")
    public SupplyMutation remove(@PathVariable long id, @PathVariable long expense, @PathVariable long file,
                                 @RequestHeader(value = KEY, required = false) UUID key, @RequestHeader(value = VERSION, required = false) Long version) {
        return files.remove(id, expense, file, key, version);
    }

    private static MediaType type(String name) {
        try {
            return MediaType.parseMediaType(name);
        } catch (RuntimeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
