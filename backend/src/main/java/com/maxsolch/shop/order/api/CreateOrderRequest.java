package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.CreateOrderCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateOrderRequest(
        @NotEmpty List<@Valid Item> items,
        /** Required unless {@code recipientLastName} + {@code recipientFirstName} are sent (checkout v2). */
        @Size(max = 255) String customerName,
        @NotBlank String phone,
        String comment,
        String promoCode,
        @NotNull String deliveryMethod,
        String npCityRef,
        String npCityName,
        String npWarehouseRef,
        String npWarehouseName,
        String paymentOptionId,
        /** Gift case: CASE (spin, default) | DISCOUNT (the tier's guaranteed discount instead), docs/GIFT-CASE.md. */
        String giftChoice,
        /** WAREHOUSE (default) | POSTOMAT | DOORS — checkout v2, V98. */
        @Size(max = 16) String npServiceType,
        /** Courier: street from /api/np/streets (ref may be blank when typed by hand), building, flat. */
        @Size(max = 64) String npStreetRef,
        @Size(max = 255) String npStreetName,
        @Size(max = 32) String npBuilding,
        @Size(max = 32) String npFlat,
        /** Recipient as on the waybill (NP wants the surname and the name apart). */
        @Size(max = 128) String recipientLastName,
        @Size(max = 128) String recipientFirstName,
        @Size(max = 128) String recipientMiddleName,
        /** «≈ доставка» the buyer saw when placing the order, and the money-transfer fee in it; only kept for checks. */
        Long npShownMinor,
        Long npShownFeeMinor) {

    /** @param userId the signed-in buyer, null for a guest; the source and the Telegram name are filled in later */
    CreateOrderCommand command(Long userId) {
        return new CreateOrderCommand(userId, userId, null,
                items.stream().map(i -> new CreateOrderCommand.Line(i.productId(), i.variantId(), i.quantity())).toList(),
                customerName, phone, comment, promoCode, deliveryMethod, npCityRef, npCityName, npWarehouseRef,
                npWarehouseName, paymentOptionId, null, giftChoice,
                new CreateOrderCommand.NpDetails(npServiceType, npStreetRef, npStreetName, npBuilding, npFlat,
                        recipientLastName, recipientFirstName, recipientMiddleName,
                        npShownMinor, npShownFeeMinor));
    }

    public record Item(
            @NotBlank String productId,
            String variantId,
            @Max(1000) int quantity) {
    }
}
