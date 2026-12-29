package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyExport;
import com.maxsolch.shop.procurement.app.SupplyList.SupplyFilter;
import com.maxsolch.shop.procurement.domain.SupplyGroup;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/** The list of the supplies as a file. */
@RestController
@RequestMapping("/api/admin/supplies")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyExportController {

    private final SupplyExport export;

    public AdminSupplyExportController(SupplyExport export) {
        this.export = export;
    }

    @GetMapping(value = "/export", produces = "text/csv;charset=utf-8")
    @Operation(summary = "The supplies of the list line by line as CSV (UTF-8 with BOM, ';'); what we pay only with the finance right")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) SupplyGroup group,
                                         @RequestParam(required = false) Long supplier) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv;charset=utf-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"supplies.csv\"")
                .body(export.csv(new SupplyFilter(q, group, supplier, null, null)).getBytes(StandardCharsets.UTF_8));
    }
}
