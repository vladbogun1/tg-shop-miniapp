package com.maxsolch.shop.marketplace.api;

import com.maxsolch.shop.marketplace.app.MarketplaceAccounts;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Rozetka seller account: sign-in, mode, commission. Main admin only. The password is write-only: no answer ever
 * carries it back.
 */
@RestController
@RequestMapping("/api/admin/marketplace/rozetka")
@RequiredSuperAdmin
@Tag(name = "Admin Marketplace", description = "Rozetka store: account, linked items, shadow orders")
@SecurityRequirement(name = "bearer-jwt")
public class AdminRozetkaAccountController {

    public record RozetkaCredentialsRequest(String username, String password) {
        @Override
        public String toString() {
            return "RozetkaCredentialsRequest[username=" + username + ", password=***]";
        }
    }

    public record RozetkaSettingsRequest(@Nullable MarketplaceMode mode,
                                  @Schema(description = "Rozetka's cut of the sale price, basis points (1080 = 10.8 %)")
                                  @Nullable Integer commissionBp) {
    }

    private final MarketplaceAccounts accounts;

    public AdminRozetkaAccountController(MarketplaceAccounts accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    @Operation(summary = "The Rozetka account: connected store, mode, commission, last check and poll")
    public MarketplaceAccounts.AccountView get() {
        return accounts.view();
    }

    @PutMapping("/credentials")
    @Operation(summary = "Sign in at Rozetka with these credentials; saved (encrypted) only when Rozetka accepts them")
    public MarketplaceAccounts.AccountView connect(@RequestBody RozetkaCredentialsRequest body) {
        return accounts.connect(body == null ? null : body.username(), body == null ? null : body.password());
    }

    @PostMapping("/check")
    @Operation(summary = "Sign in again with the saved password («Проверить вход»)")
    public MarketplaceAccounts.AccountView check() {
        return accounts.check();
    }

    @PutMapping("/settings")
    @Operation(summary = "Change the sync mode and/or the commission")
    public MarketplaceAccounts.AccountView settings(@RequestBody RozetkaSettingsRequest body) {
        return accounts.settings(body == null ? null : body.mode(), body == null ? null : body.commissionBp());
    }

    @DeleteMapping("/credentials")
    @Operation(summary = "Forget the password and switch the sync off; links and the order journal stay")
    public MarketplaceAccounts.AccountView disconnect() {
        return accounts.disconnect();
    }
}
