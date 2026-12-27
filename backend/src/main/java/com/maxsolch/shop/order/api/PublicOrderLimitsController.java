package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.GuestCheckout;
import com.maxsolch.shop.order.app.OrderGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Order limits for the cart / checkout (quantity steppers, hints). Public: the site's cart works
 * before sign-in too. Values come from «Настройки» → «Защита от ботов и спама»; 0 = no limit.
 */
@RestController
@RequestMapping("/api/public")
@Tag(name = "Public", description = "Public shop configuration")
public class PublicOrderLimitsController {

    private final OrderGuard guard;
    private final GuestCheckout guestCheckout;

    public PublicOrderLimitsController(OrderGuard guard, GuestCheckout guestCheckout) {
        this.guard = guard;
        this.guestCheckout = guestCheckout;
    }

    @GetMapping("/guest-checkout")
    @Operation(summary = "Whether an order may be placed without signing in, and its limits")
    public GuestCheckout.Offer guestCheckout() {
        return guestCheckout.offer();
    }

    @GetMapping("/order-limits")
    @Operation(summary = "Anti-bot order limits (0 = no limit)")
    public OrderGuard.Limits limits() {
        return guard.limits();
    }
}
