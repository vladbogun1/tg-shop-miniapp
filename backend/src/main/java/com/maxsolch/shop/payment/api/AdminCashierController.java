package com.maxsolch.shop.payment.api;

import com.maxsolch.shop.payment.app.CashierAdmin;
import com.maxsolch.shop.payment.app.CashierAdmin.CashierCheck;
import com.maxsolch.shop.payment.app.CashierAdmin.CashierView;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import com.maxsolch.shop.platform.web.ClientIp;
import com.maxsolch.shop.staff.app.ClientInfo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The monobank cashier of each legal seller (ФОП). A token goes in and never comes out. */
@RestController
@RequestMapping("/api/admin/cashiers")
@RequiredSuperAdmin
@Tag(name = "Admin Cashiers", description = "monobank cashier of each legal seller")
@SecurityRequirement(name = "bearer-jwt")
public class AdminCashierController {

    private final CashierAdmin cashiers;

    public AdminCashierController(CashierAdmin cashiers) {
        this.cashiers = cashiers;
    }

    public record CashierTokenRequest(@NotBlank String token, @NotBlank String code) {

        /** Never the token: a record prints its fields. */
        @Override
        public String toString() {
            return "CashierTokenRequest[…]";
        }
    }

    public record CashierEraseRequest(@NotBlank String code) {
    }

    public record CashierTaxCodesRequest(@NotNull String taxCodes) {
    }

    @GetMapping
    @Operation(summary = "The cashier of every seller")
    public List<CashierView> cashiers() {
        return cashiers.list();
    }

    @PostMapping("/{sellerId}/check")
    @Operation(summary = "Ask monobank whether the token works and whose it is")
    public CashierCheck checkCashier(@PathVariable String sellerId) {
        return cashiers.check(sellerId);
    }

    @PutMapping("/{sellerId}/token")
    @Operation(summary = "Give the seller its own cashier or replace the token; needs a fresh 2FA code")
    public List<CashierView> setCashierToken(@PathVariable String sellerId, @Valid @RequestBody CashierTokenRequest body,
                                             HttpServletRequest http) {
        return cashiers.setToken(sellerId, body.token(), body.code(), client(http));
    }

    @PostMapping("/{sellerId}/erase")
    @Operation(summary = "Erase the token; needs a fresh 2FA code")
    public List<CashierView> eraseCashierToken(@PathVariable String sellerId, @Valid @RequestBody CashierEraseRequest body,
                                               HttpServletRequest http) {
        return cashiers.eraseToken(sellerId, body.code(), client(http));
    }

    @PutMapping("/{sellerId}/tax-codes")
    @Operation(summary = "Tax rate codes of the seller's PRRO")
    public List<CashierView> setCashierTaxCodes(@PathVariable String sellerId,
                                                @Valid @RequestBody CashierTaxCodesRequest body) {
        return cashiers.setTaxCodes(sellerId, body.taxCodes());
    }

    private static ClientInfo client(HttpServletRequest http) {
        return new ClientInfo(ClientIp.of(http), null);
    }
}
