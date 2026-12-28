package com.maxsolch.shop.marketing.api;

import com.maxsolch.shop.marketing.app.AdDtos.AdLinkCreate;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkPatch;
import com.maxsolch.shop.marketing.app.AdDtos.AdOrderDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdOrderMarkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdReportDto;
import com.maxsolch.shop.marketing.app.AdLinks;
import com.maxsolch.shop.marketing.app.AdReport;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** «Реклама»: marked links, visits and orders. The money is in {@link AdminAdMoneyController}. */
@RestController
@RequestMapping("/api/admin/ads")
@RequiredAdmin
@Tag(name = "Admin ads", description = "Marked ad links, visits and orders they brought")
@SecurityRequirement(name = "bearer-jwt")
public class AdminAdController {

    private final AdLinks links;
    private final AdReport report;

    public AdminAdController(AdLinks links, AdReport report) {
        this.links = links;
        this.report = report;
    }

    @GetMapping("/links")
    @Operation(summary = "All links, archived ones too")
    public List<AdLinkDto> links() {
        return links.list();
    }

    @PostMapping("/links")
    @Operation(summary = "Create a link; the same requestId returns the link made before")
    public AdLinkDto create(@RequestBody AdLinkCreate body) {
        return links.create(body);
    }

    @PatchMapping("/links/{code}")
    @Operation(summary = "Rename, archive or restore a link")
    public AdLinkDto update(@PathVariable String code, @RequestBody AdLinkPatch body) {
        return links.update(code, body);
    }

    @GetMapping("/report")
    @Operation(summary = "Visits, sign-ins, checkouts, orders and sales per link, by the date of the click")
    public AdReportDto report(@RequestParam(required = false) String period, @RequestParam(required = false) String from,
                              @RequestParam(required = false) String to) {
        return report.report(period, from, to);
    }

    @GetMapping("/links/{code}/orders")
    @Operation(summary = "Orders brought by the clicks of the period")
    public List<AdOrderDto> orders(@PathVariable String code, @RequestParam(required = false) String period,
                                   @RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return report.orders(code, period, from, to);
    }

    @GetMapping("/orders")
    @Operation(summary = "Which of the given orders came from an ad")
    public List<AdOrderMarkDto> marks(@RequestParam List<String> ids) {
        return report.marks(ids);
    }
}
