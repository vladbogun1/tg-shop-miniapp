package com.maxsolch.shop.marketing.api;

import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyReportDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdSpendInput;
import com.maxsolch.shop.marketing.app.AdMoney;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** Spend, revenue and profit of the ads. Finance right only. */
@RestController
@RequestMapping("/api/admin/ads/money")
@RequiredAdmin
@RequiresFinance
@Tag(name = "Admin ads money", description = "Spend, revenue and profit per ad link (finance only)")
@SecurityRequirement(name = "bearer-jwt")
public class AdminAdMoneyController {

    private final AdMoney money;

    public AdminAdMoneyController(AdMoney money) {
        this.money = money;
    }

    @GetMapping
    @Operation(summary = "Money per link by the date of the click, and the typed spend of these days")
    public AdMoneyReportDto report(@RequestParam(required = false) String period,
                                   @RequestParam(required = false) String from,
                                   @RequestParam(required = false) String to) {
        return money.report(period, from, to);
    }

    @PutMapping("/{code}/spend")
    @Operation(summary = "Set what the link cost on a day; again = replace")
    public ResponseEntity<Void> put(@PathVariable String code, @RequestBody AdSpendInput body) {
        money.put(code, body);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{code}/spend/{date}")
    @Operation(summary = "Remove the spend of a day")
    public ResponseEntity<Void> remove(@PathVariable String code,
                                       @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        money.remove(code, date);
        return ResponseEntity.noContent().build();
    }
}
