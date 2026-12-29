package com.maxsolch.shop.seller.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import com.maxsolch.shop.platform.security.RequiresFinance;
import com.maxsolch.shop.seller.app.SellerAdmin;
import com.maxsolch.shop.seller.app.SellerAdmin.PlanRequest;
import com.maxsolch.shop.seller.app.SellerAdmin.SellerOption;
import com.maxsolch.shop.seller.app.SellerAdmin.SellersResponse;
import com.maxsolch.shop.seller.domain.SellerRule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** «ФОПы»: turnover and limits of each legal seller and how new orders are split between them. */
@RestController
@RequestMapping("/api/admin/sellers")
@RequiredAdmin
@Tag(name = "Admin Sellers", description = "Legal sellers (ФОП): turnover, limits, the split of new orders")
@SecurityRequirement(name = "bearer-jwt")
public class AdminSellerController {

    private final SellerAdmin sellers;

    public AdminSellerController(SellerAdmin sellers) {
        this.sellers = sellers;
    }

    public record RuleRequest(@NotNull SellerRule rule, long reserveMinor) {
    }

    @GetMapping
    @RequiresFinance
    @Operation(summary = "Every seller with this year's turnover, limit and what is left")
    public SellersResponse sellers() {
        return sellers.overview();
    }

    @GetMapping("/options")
    @Operation(summary = "Names, for the order screen")
    public List<SellerOption> sellerOptions() {
        return sellers.options();
    }

    @PutMapping("/rule")
    @RequiredSuperAdmin
    @Operation(summary = "FIXED — new orders go to the main seller; TURNOVER — split by share within the limits")
    public SellersResponse setSellerRule(@Valid @RequestBody RuleRequest body) {
        return sellers.setRule(body.rule(), body.reserveMinor());
    }

    @PutMapping("/{id}/plan")
    @RequiredSuperAdmin
    @Operation(summary = "Share, this year's limit and income outside the shop")
    public SellersResponse setSellerPlan(@PathVariable String id, @Valid @RequestBody PlanRequest body) {
        return sellers.setPlan(id, body);
    }
}
