package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.AdminOrderItems;
import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderItemSwap;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.domain.ItemChangeReason;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Goods leaving an open order: replaced by another product or just removed. */
@RestController
@RequestMapping("/api/admin/orders/{id}/items/{itemId}")
@RequiredAdmin
@Tag(name = "Admin Order Items", description = "Replacing and removing the lines of an open order")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderItemsController {

    private final AdminOrderItems items;
    private final OrderQueryService orderQueryService;

    public AdminOrderItemsController(AdminOrderItems items, OrderQueryService orderQueryService) {
        this.items = items;
        this.orderQueryService = orderQueryService;
    }

    public record ReplaceItemRequest(@NotBlank String productId, @Nullable String variantId, @Min(1) int quantity,
                                     @Nullable ItemChangeReason reason, boolean notifyCustomer) {
    }

    public record RemoveItemRequest(
            @Nullable ItemChangeReason reason, boolean notifyCustomer,
            /** The line already in the order that stands in the place of this one: recorded as a replacement. */
            @Nullable Long replacedByItemId) {
    }

    @PostMapping("/replace")
    @Operation(summary = "Replace the line with another product: one change, nothing happens when it is out of stock")
    public OrderDetailDto replace(@PathVariable String id, @PathVariable long itemId,
                                  @Valid @RequestBody ReplaceItemRequest req) {
        return orderQueryService.toDetail(items.replace(id, itemId,
                new OrderItemSwap.NewGoods(req.productId(), req.variantId(), req.quantity()),
                new OrderItemSwap.Note(req.reason(), req.notifyCustomer())));
    }

    @PostMapping("/remove")
    @Operation(summary = "Remove the line with a reason, or mark it as replaced by another line of the order")
    public OrderDetailDto remove(@PathVariable String id, @PathVariable long itemId,
                                 @Valid @RequestBody RemoveItemRequest req) {
        return orderQueryService.toDetail(items.remove(id, itemId, req.replacedByItemId(),
                new OrderItemSwap.Note(req.reason(), req.notifyCustomer())));
    }

    @DeleteMapping
    @Operation(summary = "Remove an order item (gift/line) and restore its stock; the customer is not told")
    public OrderDetailDto delete(@PathVariable String id, @PathVariable long itemId) {
        return orderQueryService.toDetail(items.remove(id, itemId, null, OrderItemSwap.Note.NONE));
    }
}
