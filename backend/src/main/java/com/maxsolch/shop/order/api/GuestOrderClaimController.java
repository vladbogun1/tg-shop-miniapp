package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.GuestOrderAdded;
import com.maxsolch.shop.order.app.GuestOrderClaims;
import com.maxsolch.shop.order.app.GuestOrderToAdd;
import com.maxsolch.shop.order.app.GuestOrders;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.error.PlatformError;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.platform.security.WebCookies;
import com.maxsolch.shop.platform.web.CurrentActor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** A signed-in customer takes the orders they placed without signing in. */
@RestController
@RequestMapping("/api")
@Tag(name = "Guest orders to account", description = "Moving orders placed without signing in to the account")
public class GuestOrderClaimController {

    public record CodeRequest(@NotBlank @Size(max = 254) String email) {
    }

    public record OpenRequest(@NotBlank @Size(max = 12) String code) {
    }

    public record AddRequest(@NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 36) String> orderIds) {
    }

    private final GuestOrderClaims claims;
    private final GuestOrders guestOrders;
    private final CurrentActor actor;

    public GuestOrderClaimController(GuestOrderClaims claims, GuestOrders guestOrders, CurrentActor actor) {
        this.claims = claims;
        this.guestOrders = guestOrders;
        this.actor = actor;
    }

    @PostMapping("/me/guest-orders/code")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Send a code to the e-mail given at the checkout; the same answer whether it has orders or not")
    public void sendCode(@Valid @RequestBody CodeRequest req) {
        claims.sendCode(customer(), req.email());
    }

    @PostMapping("/me/guest-orders/open")
    @Operation(summary = "The code from the letter: the orders of that e-mail")
    public List<GuestOrderToAdd> open(@Valid @RequestBody OpenRequest req) {
        return claims.open(customer(), req.code());
    }

    @PostMapping("/me/guest-orders/add")
    @Operation(summary = "Move the chosen orders to my account (after the code)")
    public List<GuestOrderAdded> add(@Valid @RequestBody AddRequest req) {
        return claims.add(customer(), req.orderIds());
    }

    /** Under the path of the guest cookie: the browser sends it only here. */
    @PostMapping("/guest/orders/{id}/claim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Move the order opened in the browser of the checkout to my account")
    public void addOpened(@PathVariable String id, HttpServletRequest request) {
        claims.addOpened(customer(), guestOrders.open(id, WebCookies.read(request, WebCookies.GUEST_ORDER)));
    }

    /** 401 and not 403 for an expired sign-in, on every path: the site then renews it and repeats the request. */
    private long customer() {
        AuthPrincipal who = actor.principal();
        if (who.role() != Role.CUSTOMER) {
            throw new DomainException.Unauthorized(PlatformError.NOT_AUTHENTICATED);
        }
        return who.telegramUserId();
    }
}
