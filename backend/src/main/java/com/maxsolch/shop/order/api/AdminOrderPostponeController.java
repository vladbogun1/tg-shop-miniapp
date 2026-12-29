package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderPostpone;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.domain.PaymentPostponement;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** «Отложить»: the customer pays later than the usual deadline. */
@RestController
@RequestMapping("/api/admin/orders/{id}/postpone")
@RequiredAdmin
@Tag(name = "Admin Order Postpone", description = "More time to pay for a new order")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderPostponeController {

    private final OrderPostpone postpone;
    private final OrderQueryService orderQueryService;

    public AdminOrderPostponeController(OrderPostpone postpone, OrderQueryService orderQueryService) {
        this.postpone = postpone;
        this.orderQueryService = orderQueryService;
    }

    public record PostponeRequest(@Min(1) @Max(PaymentPostponement.MAX_DAYS) int days) {
    }

    @PostMapping
    @Operation(summary = "The payment deadline becomes now + days; the order is not cancelled for non-payment before it")
    public OrderDetailDto postpone(@PathVariable String id, @Valid @RequestBody PostponeRequest req) {
        return orderQueryService.toDetail(postpone.postpone(id, req.days()));
    }
}
