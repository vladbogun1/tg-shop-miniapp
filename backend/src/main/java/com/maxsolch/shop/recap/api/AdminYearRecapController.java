package com.maxsolch.shop.recap.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.recap.app.RecapDtos.RecapPageDto;
import com.maxsolch.shop.recap.app.RecapDtos.RecapStatusDto;
import com.maxsolch.shop.recap.app.YearRecap;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * «Итоги года». Publishing needs no higher right for the same reason as in «Что нового»: the script signs in as the
 * technical admin, a plain one; it is in the audit log, and the panel isolates the page in a sandboxed frame.
 */
@RestController
@RequestMapping("/api/admin/year-recap")
@RequiredAdmin
@Tag(name = "Admin year recap", description = "The year in review, a page per admin")
@SecurityRequirement(name = "bearer-jwt")
public class AdminYearRecapController {

    private final YearRecap recap;

    public AdminYearRecapController(YearRecap recap) {
        this.recap = recap;
    }

    @GetMapping("/{year}")
    @Operation(summary = "Is there a recap for this admin")
    public RecapStatusDto status(@PathVariable int year) {
        return recap.status(year);
    }

    @GetMapping("/{year}/page")
    @Operation(summary = "The recap page of this admin")
    public RecapPageDto page(@PathVariable int year) {
        return recap.page(year);
    }

    @PutMapping("/{year}/pages/{adminId}")
    @Operation(summary = "Publish the page of an admin; again = replace it")
    public ResponseEntity<Void> publish(@PathVariable int year, @PathVariable long adminId, @RequestBody RecapPageDto body) {
        recap.publish(year, adminId, body.html());
        return ResponseEntity.noContent().build();
    }
}
