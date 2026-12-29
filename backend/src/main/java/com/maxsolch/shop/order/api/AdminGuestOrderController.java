package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.AdminGuestOrder;
import com.maxsolch.shop.order.app.GuestContactDto;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The e-mail and the personal link of an order placed without signing in. */
@RestController
@RequestMapping("/api/admin/orders/{id}/guest")
@RequiredAdmin
@Tag(name = "Admin Guest Order", description = "The contact of an order placed without signing in")
@SecurityRequirement(name = "bearer-jwt")
public class AdminGuestOrderController {

    private final AdminGuestOrder guest;

    public AdminGuestOrderController(AdminGuestOrder guest) {
        this.guest = guest;
    }

    public record GuestEmailRequest(@NotBlank @Size(max = 254) String email) {
    }

    @GetMapping
    @Operation(summary = "The address and how the last letter is doing")
    public GuestContactDto contact(@PathVariable String id) {
        return guest.contact(id);
    }

    @PutMapping("/email")
    @Operation(summary = "Another address: the old link stops working, a new one is sent")
    public GuestContactDto changeEmail(@PathVariable String id, @Valid @RequestBody GuestEmailRequest req) {
        return guest.changeEmail(id, req.email());
    }

    @PostMapping("/letter")
    @Operation(summary = "Send the link again; close=true closes the old link first")
    public GuestContactDto sendLink(@PathVariable String id, @RequestParam(defaultValue = "false") boolean close) {
        return guest.sendLink(id, close);
    }
}
