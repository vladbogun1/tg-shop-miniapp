package com.maxsolch.shop.procurement.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.procurement.app.SupplyDayRates;
import com.maxsolch.shop.procurement.app.SupplyDayRates.SupplyDayRate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** The rate of a day, where the person types it. */
@RestController
@RequestMapping("/api/admin/supplies/{id}/rate")
@RequiredAdmin
@Tag(name = "Admin Supplies", description = "Supplies: reading of the orders, check, receiving")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSupplyRateController {

    private final SupplyDayRates rates;

    public AdminSupplyRateController(SupplyDayRates rates) {
        this.rates = rates;
    }

    @GetMapping
    @Operation(summary = "The official NBU rate for a date, today by default")
    public SupplyDayRate rate(@PathVariable long id, @RequestParam String currency, @RequestParam(required = false) LocalDate date) {
        return rates.of(id, currency, date);
    }
}
