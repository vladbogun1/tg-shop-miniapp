package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.ItemChangeReason;
import com.maxsolch.shop.order.domain.OrderItemChange;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.time.Instant;
import java.util.List;

/** What became of the order's goods since the checkout, ready to draw under the lines. */
public record ItemHistoryDto(
        /** Current lines first (in their order), then what left the order for good. */
        List<GroupDto> groups,
        /** The total at the checkout; null when nothing changed it or it cannot be told. */
        @Nullable Long initialTotalMinor,
        /** Customer only: returns and exchanges of the lines (the admin has its own records). */
        List<ReturnedDto> returns,
        /** Admin only: lines added minutes ago — removing another one is most likely a replacement. */
        List<Long> recentlyAddedIds) {

    /** Entries of one line, newest first; {@code itemId} null = the line is not in the order any more. */
    public record GroupDto(@Nullable Long itemId, List<EntryDto> entries) {
    }

    public record EntryDto(
            @Schema(implementation = OrderItemChange.Kind.class) String kind,
            @Nullable String productId,
            /** Null = removed before the history was kept, the name is lost (admin only). */
            @Nullable String title,
            @Nullable String variantName,
            @Nullable String imageUrl,
            @Nullable Long priceMinor,
            boolean gift,
            /** QUANTITY, MERGED_IN: how many there were; 0 otherwise. */
            int fromQuantity,
            int quantity,
            @Schema(implementation = ItemChangeReason.class) @Nullable String reason,
            Instant at,
            /** MERGED_IN: the order the line came from. */
            @Nullable String fromOrderId,
            @Nullable AdminDto admin) {
    }

    /** Who did it and what it did to the total; never sent to the customer. */
    public record AdminDto(@Nullable String name, boolean customerNotified,
                           @Nullable Long totalBeforeMinor, @Nullable Long totalAfterMinor) {
    }

    /** {@code refunded}: money went back; {@code newOrderId}: exchanged, the replacement is that order. */
    public record ReturnedDto(long itemId, int quantity, Instant at, boolean refunded, @Nullable String newOrderId) {
    }
}
