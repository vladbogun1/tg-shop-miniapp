package com.maxsolch.shop.order.app;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.time.Instant;

@lombok.Builder
public record OrderCardDto(
        String id,
        String customerName,
        long totalMinor,
        String currency,
        int itemsCount,
        @Schema(implementation = com.maxsolch.shop.order.domain.DeliveryMethod.class) @Nullable String deliveryMethod,
        String paymentOptionTitle,
        long unreadCount,
        Instant createdAt,
        @Schema(implementation = com.maxsolch.shop.order.domain.OrderStatus.class) String status,
        boolean paid,
        /** Amount received (online payments + admin-recorded), so the card can tell a partial payment from a full one. */
        long receivedMinor,
        /** Deadline to pay online; null for orders placed before online payment existed. */
        @Nullable Instant paymentDueAt,
        /** The admin agreed to wait for the money and it has not come yet (V128): the card is blue. */
        boolean paymentPostponed,
        /** Still to pay online right now (0 once the online part — whole order or prepayment — is covered). */
        long amountDueMinor,
        /** MINIAPP | WEB | ADMIN — where the order was placed. */
        @Schema(implementation = com.maxsolch.shop.order.domain.OrderSource.class) String source,
        /** Placed on the site without signing in (V121). */
        boolean guest,
        /** PENDING | APPROVED | DECLINED — customer's cancellation request; null = none. */
        @Schema(implementation = com.maxsolch.shop.order.domain.CancelRequestStatus.class) @Nullable String cancelRequestStatus,
        /** In the archive (V68): shown only with the «Архив» filter / in a customer's profile. */
        boolean archived,
        /** IN_TRANSIT | RECEIVED | null — refused parcel on its way back (V68). */
        @Schema(allowableValues = {"IN_TRANSIT", "RECEIVED"}) @Nullable String returnStatus,
        /** Units on their way back right now (the «Едет назад» card shows only these). */
        int returningUnits,
        /** Units already given back (received / restocked / written off) — «Возврат 1 из 3» on the card. */
        int returnedUnits,
        /** What is in the order, for the picture strip on the card. */
        java.util.List<CardLine> lines,
        /** This order is the replacement of an exchange on that order (V69); null = not. */
        @Nullable String exchangeOfId,
        /** Replacement orders created by exchanges on this one (V69), oldest first. */
        java.util.List<String> exchangeOrderIds,
        /** Refused at the Nova Poshta branch (partial pickup, V72): the card shows total − this. */
        long uncollectedMinor,
        /** The waybill, the stage of its parcel (see {@link OrderShipmentView.ShipmentBrief}) and the NP tracking page. */
        @Nullable String trackingNumber,
        @Nullable String shipmentStage,
        @Nullable String trackingUrl) {

    /**
     * @param returning units of this line on their way back
     * @param returned  units of this line already given back
     * @param returningMinor what the units on their way back cost (paid price) — the «Едет назад» card shows it
     */
    public record CardLine(@Nullable String imageUrl, String title, int quantity, int returning, int returned, boolean gift,
                           long returningMinor) {
    }
}
