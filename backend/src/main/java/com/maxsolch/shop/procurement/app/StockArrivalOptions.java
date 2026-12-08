package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductQueues;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchLineOptionDto;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * What the «Приход на склад» dialog offers for one product: the arrived batch lines the units may have come with,
 * how many people wait (they get the units first) and, for admins with «Финансы» only, the last cost per line to
 * prefill the price. Without «Финансы» no money leaves the server: the admin types the purchase price blind.
 */
@Service
public class StockArrivalOptions {

    /** Last known cost of a line (variant; null = the product), split as purchase + delivery per unit. */
    public record LastCostDto(@Nullable String variantId, long purchaseMinor, @Nullable Long extraMinor) {
    }

    /**
     * {@code showCost} = the admin may see money; when false {@code lastCosts} is empty and the batch lines carry
     * no cost.
     */
    public record StockArrivalOptionsDto(boolean showCost, int waitingPeople, int waitingUnits,
                                         List<BatchLineOptionDto> batchLines,
                                         @Schema(description = "Empty without «Финансы»") List<LastCostDto> lastCosts) {
    }

    private final Products products;
    private final LotLedger ledger;
    private final LotSources sources;
    private final ProductQueues queues;
    private final AdminAccess access;
    private final CurrentActor actor;

    public StockArrivalOptions(Products products, LotLedger ledger, LotSources sources, ProductQueues queues,
                               AdminAccess access, CurrentActor actor) {
        this.products = products;
        this.ledger = ledger;
        this.sources = sources;
        this.queues = queues;
        this.access = access;
        this.actor = actor;
    }

    @Transactional(readOnly = true)
    public StockArrivalOptionsDto of(String productId) {
        Product p = products.findById(toBytes(productId))
                .orElseThrow(() -> new DomainException.NotFound(ProcurementError.PRODUCT_NOT_FOUND));
        boolean finance = access.canSeeFinance(actor.userId());
        List<StockLot> lots = ledger.lotsOfProduct(p.getId());
        List<BatchLineOptionDto> lines = sources.batchLines(p, lots);
        int[] waiting = queues.waitingByProduct().getOrDefault(UuidUtil.toString(p.getId()), new int[]{0, 0});
        if (!finance) {
            return new StockArrivalOptionsDto(false, waiting[0], waiting[1],
                    lines.stream().map(StockArrivalOptions::withoutCost).toList(), List.of());
        }
        return new StockArrivalOptionsDto(true, waiting[0], waiting[1], lines, lastCosts(p, lots, lines));
    }

    /** The newest priced hand lot of each line, else the newest batch line's cost. */
    private static List<LastCostDto> lastCosts(Product p, List<StockLot> lots, List<BatchLineOptionDto> lines) {
        List<byte[]> keys = new ArrayList<>();
        if (p.hasVariants()) {
            p.getVariants().forEach(v -> keys.add(v.getId()));
        } else {
            keys.add(null);
        }
        List<LastCostDto> out = new ArrayList<>();
        for (byte[] key : keys) {
            String vid = key == null ? null : UuidUtil.toString(key);
            StockLot hand = lots.stream()
                    .filter(l -> !l.batch() && l.getUnitCostMinor() != null && Arrays.equals(l.getVariantId(), key))
                    .max(Comparator.comparing(StockLot::getId)).orElse(null);
            if (hand != null) {
                Long extra = hand.getUnitExtraMinor();
                out.add(new LastCostDto(vid, hand.getUnitCostMinor() - (extra == null ? 0 : extra), extra));
                continue;
            }
            lines.stream()
                    .filter(l -> l.costUnitMinor() != null && java.util.Objects.equals(l.variantId(), vid))
                    .findFirst() // newest batch first
                    .ifPresent(l -> out.add(new LastCostDto(vid, l.costUnitMinor(), null)));
        }
        return out;
    }

    private static BatchLineOptionDto withoutCost(BatchLineOptionDto l) {
        return new BatchLineOptionDto(l.batchItemId(), l.batchId(), l.batchTitle(), l.variantId(), l.variantName(),
                l.qtyArrived(), l.onLots(), null, false, l.arrivedAt());
    }

    private static byte[] toBytes(String id) {
        try {
            return UuidUtil.toBytes(id);
        } catch (IllegalArgumentException e) {
            throw new DomainException.NotFound(ProcurementError.PRODUCT_NOT_FOUND);
        }
    }
}
