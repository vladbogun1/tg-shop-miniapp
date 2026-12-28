package com.maxsolch.shop.delivery.api;

import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService;
import com.maxsolch.shop.delivery.app.NpAccountAdmin;
import com.maxsolch.shop.delivery.app.NpAccountAdmin.AccountsResponse;
import com.maxsolch.shop.delivery.app.NpWebhookSubscriptions;
import com.maxsolch.shop.delivery.domain.NpTrackingPush.Subscription;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** «Кабинеты Новой почты»; the work is {@link NpAccountAdmin}. Keys and the choice of cabinet — the main admin only. */
@RestController
@RequestMapping("/api/admin/np/accounts")
@RequiredAdmin
@Tag(name = "Admin Nova Poshta accounts", description = "NP cabinets: keys, senders, who makes new waybills")
@SecurityRequirement(name = "bearer-jwt")
public class AdminNpAccountController {

    private final NpAccountAdmin accounts;
    private final NpWebhookSubscriptions subscriptions;

    public AdminNpAccountController(NpAccountAdmin accounts, NpWebhookSubscriptions subscriptions) {
        this.accounts = accounts;
        this.subscriptions = subscriptions;
    }

    public record NewAccountRequest(String name, String key) {
        @Override
        public String toString() {
            return "NewAccountRequest[" + name + "]";
        }
    }

    public record AccountNameRequest(String name) {
    }

    public record AccountKeyRequest(String key) {
        @Override
        public String toString() {
            return "AccountKeyRequest[…]";
        }
    }

    /** {@code companyTin}: blank = the ЄДРПОУ/ІПН of the sender counterparty from the cabinet. */
    public record SubscribeRequest(String companyTin) {
    }

    @GetMapping
    @Operation(summary = "Every cabinet with its sender and what still depends on it (never the key)")
    public AccountsResponse accounts() {
        return accounts.list();
    }

    @PostMapping
    @RequiredSuperAdmin
    @Operation(summary = "Add a cabinet; the key is checked at Nova Poshta first")
    public AccountsResponse addAccount(@RequestBody NewAccountRequest body) {
        return accounts.add(body.name(), body.key());
    }

    @PutMapping("/{id}/name")
    @RequiredSuperAdmin
    @Operation(summary = "Rename a cabinet")
    public AccountsResponse renameAccount(@PathVariable String id, @RequestBody AccountNameRequest body) {
        return accounts.rename(id, body.name());
    }

    @PutMapping("/{id}/key")
    @RequiredSuperAdmin
    @Operation(summary = "Another key of the same cabinet")
    public AccountsResponse changeAccountKey(@PathVariable String id, @RequestBody AccountKeyRequest body) {
        return accounts.changeKey(id, body.key());
    }

    @DeleteMapping("/{id}/key")
    @RequiredSuperAdmin
    @Operation(summary = "Erase the key (refused while parcels need it)")
    public AccountsResponse eraseAccountKey(@PathVariable String id) {
        return accounts.eraseKey(id);
    }

    @PostMapping("/{id}/select")
    @RequiredSuperAdmin
    @Operation(summary = "New waybills are made in this cabinet from now on")
    public AccountsResponse selectAccount(@PathVariable String id) {
        return accounts.select(id);
    }

    @PostMapping("/{id}/close")
    @RequiredSuperAdmin
    @Operation(summary = "No new waybills; the old ones are served on")
    public AccountsResponse closeAccount(@PathVariable String id) {
        return accounts.close(id);
    }

    @PostMapping("/{id}/reopen")
    @RequiredSuperAdmin
    @Operation(summary = "Open a closed cabinet again")
    public AccountsResponse reopenAccount(@PathVariable String id) {
        return accounts.reopen(id);
    }

    @DeleteMapping("/{id}")
    @RequiredSuperAdmin
    @Operation(summary = "Delete a cabinet that never made a waybill")
    public AccountsResponse deleteAccount(@PathVariable String id) {
        return accounts.delete(id);
    }

    @PostMapping("/{id}/check-key")
    @Operation(summary = "«Проверить ключ»: one authorised call to Nova Poshta")
    public NovaPoshtaSenderService.KeyCheck checkKey(@PathVariable String id) {
        return accounts.checkKey(id);
    }

    @PostMapping("/{id}/sender/load")
    @Operation(summary = "«Загрузить из кабинета НП»: counterparty + contact persons via the API")
    public AccountsResponse loadSender(@PathVariable String id) {
        return accounts.loadSender(id);
    }

    @PutMapping("/{id}/sender")
    @Operation(summary = "Save the contact, phone and sending branches")
    public AccountsResponse saveSender(@PathVariable String id,
                                       @RequestBody NovaPoshtaSenderService.SenderConfig body) {
        return accounts.saveSender(id, body);
    }

    @GetMapping("/{id}/webhook")
    @Operation(summary = "Webhook config and current subscriptions of the cabinet")
    public NpWebhookSubscriptions.WebhookStatus webhookStatus(@PathVariable String id) {
        return subscriptions.status(id);
    }

    @PostMapping("/{id}/webhook/subscribe")
    @Operation(summary = "Create a «legal» tracking push subscription to this server")
    public Subscription subscribeWebhook(@PathVariable String id,
                                         @RequestBody(required = false) SubscribeRequest body) {
        return subscriptions.subscribe(id, body == null ? null : body.companyTin());
    }

    @DeleteMapping("/{id}/webhook/subscriptions/{subscription}")
    @Operation(summary = "Delete a tracking push subscription")
    public void unsubscribeWebhook(@PathVariable String id, @PathVariable String subscription) {
        subscriptions.unsubscribe(id, subscription);
    }
}
