package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.app.OrderSellers;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Which legal seller (ФОП) an order belongs to; the work is {@link OrderSellers}. */
@RestController
@RequestMapping("/api/admin/orders")
@RequiredAdmin
@Tag(name = "Admin Order Seller", description = "The legal seller (ФОП) of an order")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderSellerController {

    private final OrderSellers sellers;
    private final OrderQueryService orderQueryService;

    public AdminOrderSellerController(OrderSellers sellers, OrderQueryService orderQueryService) {
        this.sellers = sellers;
        this.orderQueryService = orderQueryService;
    }

    public record OrderSellerRequest(@NotBlank String sellerId) {
    }

    public record MoveOrdersRequest(@NotBlank String fromSellerId, @NotBlank String toSellerId) {
    }

    @PostMapping("/{id}/seller")
    @Operation(summary = "Hand the order over to another seller; refused once it has a waybill or money in another cashier")
    public OrderDetailDto changeOrderSeller(@PathVariable String id, @Valid @RequestBody OrderSellerRequest body) {
        return orderQueryService.toDetail(sellers.change(id, body.sellerId()));
    }

    @PostMapping("/seller-move")
    @RequiredSuperAdmin
    @Operation(summary = "Hand over every order of a seller that has no waybill yet")
    public OrderSellers.Moved moveSellerOrders(@Valid @RequestBody MoveOrdersRequest body) {
        return sellers.moveUnshipped(body.fromSellerId(), body.toSellerId());
    }
}
