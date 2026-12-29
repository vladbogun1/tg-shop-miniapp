package com.maxsolch.shop.procurement.app;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

/** Admin API of the money side («Финансы» only). All amounts are UAH kopecks unless named {@code *Fx}. */
public final class CostingDtos {

    private CostingDtos() {
    }

    // ----- P&L of a batch (§5А.3)

    /** {@code sold} — in paid (sold) orders only; {@code reserved} — in orders still awaiting online payment. */
    public record BatchSalesLineDto(long itemId, String title, @Nullable String variantName, int arrived, int sold,
                                    int reserved, int left, @Nullable Long costUnitMinor, long revenueMinor, long costMinor,
                                    long profitMinor) {
    }

    public record BatchSalesDto(long batchId, long spentMinor, long revenueMinor, long costOfSoldMinor,
                                long profitMinor, @Nullable Double marginPct, int arrived, int sold, int reserved, int left,
                                long leftValueMinor, @Nullable Instant arrivedAt, @Nullable Instant soldOutAt, @Nullable Integer daysToSellOut,
                                boolean preliminary, List<BatchSalesLineDto> lines) {
    }

    // ----- product (§5А.3)

    /**
     * One lot of a product. {@code purchaseUnitMinor + extraUnitMinor = unitCostMinor} when both are known: for a
     * BATCH lot from the batch (purchase {@code unitPriceFx} × {@code fxRate} + its share of the expenses), for an
     * OPENING / MANUAL lot as the admin typed them ({@code extraUnitMinor} null = the cost was typed as one number).
     */
    public record LotDto(long id, @Nullable String variantId, @Nullable String variantName, @Schema(allowableValues = {"OPENING", "BATCH", "MANUAL"}) String kind, @Nullable Long batchId,
                         @Nullable String batchTitle, int qtyIn, int qtyLeft, @Nullable Long unitCostMinor, boolean preliminary,
                         Instant createdAt, @Nullable Long batchItemId, @Nullable Long purchaseUnitMinor,
                         @Nullable Long extraUnitMinor, @Nullable String currency, @Nullable Long unitPriceFx,
                         @Nullable BigDecimal fxRate, @Nullable Instant arrivedAt) {
    }

    /** {@code current*} = the lot that sells next (the oldest with units left, FIFO). */
    public record ProductCostDto(String productId, long priceMinor, @Nullable Long currentCostMinor,
                                 @Nullable Boolean currentPreliminary, @Nullable Long marginMinor, @Nullable Double marginPct,
                                 @Nullable Double markupPct, int stock, int onLots, List<LotDto> lots) {
    }

    public record ReconcileDto(int keys, int fixed, List<String> details) {
    }

    // ----- order (§5А.3)

    public record OrderLineCostDto(long itemId, String title, @Nullable String variantName, boolean gift, int units,
                                   long revenueMinor, long costMinor, int unknownUnits, boolean preliminary) {
    }

    /**
     * profit = revenue − cost of goods − acquiring fee; {@code complete} = every unit has a known cost.
     */
    public record OrderProfitDto(String orderId, long revenueMinor, long costMinor, long feeMinor,
                                 boolean feeEstimated, long profitMinor, @Nullable Double marginPct, boolean complete,
                                 boolean preliminary, List<OrderLineCostDto> lines) {
    }

    // ----- report «Метрики → Маржа» (§5А.3)

    public record MarginRowDto(String key, String label, int units, long revenueMinor, long costMinor,
                               long profitMinor, Double marginPct, long unknownRevenueMinor) {
    }

    /**
     * Sums are over the sales whose cost is known; {@code knownShare} = their part of the revenue.
     */
    public record MarginReportDto(Instant from, Instant to, long revenueMinor, long knownRevenueMinor,
                                  Double knownShare, long costMinor, long feeMinor, long giftsCostMinor,
                                  long profitMinor, Double marginPct, long stockValueMinor, int stockUnits,
                                  int stockUnknownUnits, List<MarginRowDto> byProduct, List<MarginRowDto> byBrand,
                                  List<MarginRowDto> byCategory, List<MarginRowDto> byBatch) {
    }
}
