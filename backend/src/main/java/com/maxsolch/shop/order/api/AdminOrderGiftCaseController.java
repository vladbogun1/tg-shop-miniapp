package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.AdminOrderGiftCase;
import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Taking a gift case back from an open order, so that another one can be given. */
@RestController
@RequestMapping("/api/admin/orders/{id}/gift-case")
@RequiredAdmin
@Tag(name = "Admin Order Gift Case", description = "Taking a gift case back from an open order")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderGiftCaseController {

    private final AdminOrderGiftCase giftCase;
    private final OrderQueryService orderQueryService;

    public AdminOrderGiftCaseController(AdminOrderGiftCase giftCase, OrderQueryService orderQueryService) {
        this.giftCase = giftCase;
        this.orderQueryService = orderQueryService;
    }

    @DeleteMapping
    @Operation(summary = "Take back a case whose prize is a discount or a code; its unused code stops working")
    public OrderDetailDto withdraw(@PathVariable String id) {
        return orderQueryService.toDetail(giftCase.withdraw(id));
    }
}
