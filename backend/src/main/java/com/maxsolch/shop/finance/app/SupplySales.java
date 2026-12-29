package com.maxsolch.shop.finance.app;

import com.maxsolch.shop.finance.app.BatchMarginService.Detailed;
import com.maxsolch.shop.finance.app.BatchMarginService.Sold;
import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.app.BatchCatalog;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesDto;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchSalesLineDto;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What was sold of a supply and what it brought: by the same rules as the money of its batch. */
@Service
public class SupplySales {

    /**
     * Sums in UAH kopecks.
     *
     * @param preliminary not all costs are known or closed yet
     * @param profitMinor null — some of the sold units have no known cost
     */
    public record SupplySalesView(int arrived, int sold, int reserved, int left, long revenueMinor, long costMinor, Long profitMinor, long leftMinor,
                                  boolean preliminary, List<SupplySoldLine> lines, List<SupplySale> sales) {

        static final SupplySalesView NONE = new SupplySalesView(0, 0, 0, 0, 0, 0, 0L, 0, true, List.of(), List.of());
    }

    /**
     * What became of the units that came by one line of the supply.
     *
     * @param reserved  in orders that still await their payment
     * @param unitMinor what one unit cost with its share of the expenses; null — not known for all of them
     * @param average   the units cost differently and {@code unitMinor} is their average
     */
    public record SupplySoldLine(String lineId, int arrived, int sold, int reserved, int left, Long unitMinor, boolean average) {

        static SupplySoldLine of(String lineId, List<BatchSalesLineDto> receipts) {
            List<Long> units = receipts.stream().map(BatchSalesLineDto::costUnitMinor).distinct().toList();
            int arrived = receipts.stream().mapToInt(BatchSalesLineDto::arrived).sum();
            Long unit = units.contains(null) ? null : units.size() == 1 ? units.getFirst()
                    : (Long) Money.quotient(receipts.stream().mapToLong(r -> r.costUnitMinor() * r.arrived()).sum(), arrived);
            return new SupplySoldLine(lineId, arrived, receipts.stream().mapToInt(BatchSalesLineDto::sold).sum(),
                    receipts.stream().mapToInt(BatchSalesLineDto::reserved).sum(), receipts.stream().mapToInt(BatchSalesLineDto::left).sum(), unit, units.size() > 1);
        }
    }

    /**
     * Units of one line of the supply in one order.
     *
     * @param lineId    null — of a batch that was received in the old section
     * @param unitMinor null — the cost is not known
     */
    public record SupplySale(String orderId, Instant at, String lineId, String title, String variant, int units, long revenueMinor, Long unitMinor,
                             Long profitMinor) {
    }

    private final BatchCatalog batches;
    private final BatchMarginService margin;

    SupplySales(BatchCatalog batches, BatchMarginService margin) {
        this.batches = batches;
        this.margin = margin;
    }

    @Transactional(readOnly = true)
    public SupplySalesView of(long supplyId) {
        PreorderBatch batch = batches.batchOfSupply(supplyId).orElse(null);
        if (batch == null) {
            return SupplySalesView.NONE;
        }
        Detailed d = margin.detailed(batch.getId());
        BatchSalesDto t = d.totals();
        Map<Long, BatchSalesLineDto> names = t.lines().stream().collect(Collectors.toMap(BatchSalesLineDto::itemId, Function.identity()));
        Map<Long, PreorderBatchItem> receipts = batches.receiptsOf(batch.getId()).stream().collect(Collectors.toMap(PreorderBatchItem::getId, Function.identity()));
        List<SupplySale> all = d.sales().stream().map(s -> sale(s, names.get(s.itemId()), receipts.get(s.itemId()).getSupplyLineId())).toList();
        boolean known = all.stream().allMatch(s -> s.unitMinor() != null);
        return new SupplySalesView(t.arrived(), t.sold(), t.reserved(), t.left(), t.revenueMinor(), t.costOfSoldMinor(), known ? (Long) t.profitMinor() : null,
                t.leftValueMinor(), t.preliminary(), lines(t.lines(), receipts), all);
    }

    private static List<SupplySoldLine> lines(List<BatchSalesLineDto> all, Map<Long, PreorderBatchItem> receipts) {
        Map<Long, List<BatchSalesLineDto>> byLine = new TreeMap<>();
        for (BatchSalesLineDto l : all) {
            Long line = receipts.get(l.itemId()).getSupplyLineId();
            if (line != null && l.arrived() > 0) {
                byLine.computeIfAbsent(line, k -> new ArrayList<>()).add(l);
            }
        }
        return byLine.entrySet().stream().map(e -> SupplySoldLine.of(String.valueOf(e.getKey()), e.getValue())).toList();
    }

    private static SupplySale sale(Sold s, BatchSalesLineDto name, Long line) {
        Long unit = s.cost().minor();
        return new SupplySale(s.orderId(), s.at(), line == null ? null : String.valueOf(line), name.title(), name.variantName(), s.qty(), s.revenueMinor(), unit,
                unit == null ? null : (Long) (s.revenueMinor() - unit * s.qty()));
    }
}
