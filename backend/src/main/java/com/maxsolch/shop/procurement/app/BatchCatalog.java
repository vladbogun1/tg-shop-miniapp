package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import com.maxsolch.shop.procurement.app.BatchDtos.EtaDto;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Read side of batches for the modules above procurement (the pre-order queue, the margin report): which batches
 * are on the way, what lines they bring and when they are expected. Nobody outside procurement reads the batch
 * repositories directly.
 */
@Service
public class BatchCatalog {

    /** Goods a batch still has to bring; {@code variantId} null = a product without variants. */
    public record ComingLine(byte[] productId, byte[] variantId, PreorderBatch batch) {
    }

    /** A product (variant) named in a batch. */
    public record Goods(byte[] productId, byte[] variantId) {
    }

    private final PreorderBatchRepository batches;
    private final PreorderBatchItemRepository items;
    private final SupplyLineRepository supplyLines;
    private final SupplyRepository supplies;

    public BatchCatalog(PreorderBatchRepository batches, PreorderBatchItemRepository items,
                        SupplyLineRepository supplyLines, SupplyRepository supplies) {
        this.batches = batches;
        this.items = items;
        this.supplyLines = supplyLines;
        this.supplies = supplies;
    }

    public Optional<PreorderBatch> find(long id) {
        return batches.findById(id);
    }

    public PreorderBatch require(long id) {
        return batches.findById(id).orElseThrow(() -> new DomainException.NotFound(ProcurementError.BATCH_NOT_FOUND_BY_ID, String.valueOf(id)));
    }

    /** What came with a batch, as the money sees it (a plan carried over from the old screen is not an arrival). */
    public List<PreorderBatchItem> receiptsOf(long batchId) {
        return items.findByBatchIdOrderByIdAsc(batchId).stream().filter(i -> !i.plan()).toList();
    }

    /** What was ordered in a batch, whether it came or not. */
    public List<Goods> goodsOf(long batchId) {
        Optional<Supply> supply = supplies.findByBatchId(batchId);
        if (supply.isEmpty()) {
            return items.findByBatchIdOrderByIdAsc(batchId).stream()
                    .map(i -> new Goods(i.getProductId(), i.getVariantId())).toList();
        }
        return supplyLines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(supply.get().getId()).stream()
                .filter(l -> l.getState() == SupplyLine.State.ACTIVE && l.getProductId() != null)
                .map(l -> new Goods(l.getProductId(), l.getVariantId())).toList();
    }

    /** The goods chosen for a supply, also before it is fixed. @param lineId null — all of them */
    public List<Goods> goodsOfSupply(long supplyId, Long lineId) {
        supplies.findById(supplyId).filter(s -> !s.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        return supplyLines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(supplyId).stream()
                .filter(l -> l.getState() == SupplyLine.State.ACTIVE && l.getProductId() != null && (lineId == null || lineId.equals(l.getId())))
                .map(l -> new Goods(l.getProductId(), l.getVariantId())).toList();
    }

    /** The batch where the money of a supply is; empty — the order is not fixed yet. */
    public Optional<PreorderBatch> batchOfSupply(long supplyId) {
        Supply s = supplies.findById(supplyId).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        return s.getBatchId() == null ? Optional.empty() : batches.findById(s.getBatchId());
    }

    /** One box came, another one is still expected. */
    public boolean partlyArrived(long batchId) {
        return supplies.findByBatchId(batchId).map(s -> s.getPhase() == Supply.Phase.PARTIAL).orElse(false);
    }

    /** Units that arrived through batches marked arrived in [from, to). */
    public long arrivedUnitsBetween(Instant from, Instant to) {
        return items.arrivedBetween(from, to);
    }

    /** Everything on the way, newest batch first. */
    public List<ComingLine> onTheWay() {
        return Stream.concat(supplyLines.expected().stream(), items.expectedWithoutSupply().stream())
                .map(r -> new ComingLine((byte[]) r[0], (byte[]) r[1], (PreorderBatch) r[2])).toList();
    }

    /** Of what is on the way, the part customers may see: its pre-order is open. */
    public List<ComingLine> publicLines() {
        return onTheWay().stream().filter(l -> l.batch().isPreorderOpen()).toList();
    }

    /** The same, for one product. */
    public List<ComingLine> publicLines(byte[] productId) {
        return publicLines().stream().filter(l -> Arrays.equals(l.productId(), productId)).toList();
    }

    /** When goods are expected, as the customer sees it (the batch, or the rest of it, is still on the way). */
    public static EtaDto eta(PreorderBatch b, LocalDate today) {
        PreorderBatch.EtaMode mode = b.etaModeEnum();
        boolean hidden = mode == PreorderBatch.EtaMode.HIDDEN;
        return new EtaDto(b.getStatus() == PreorderBatch.Status.ORDERED ? "ordered" : "in_transit",
                mode.name(),
                hidden ? null : b.getEtaFrom(),
                hidden || mode == PreorderBatch.EtaMode.DATE ? null : b.getEtaTo(),
                mode == PreorderBatch.EtaMode.APPROX ? com.maxsolch.shop.procurement.domain.BatchEta.approxWeeks(b.getEtaTo(), today) : null,
                b.getPublicNote());
    }
}
