package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PreorderBatchItemRepository extends JpaRepository<PreorderBatchItem, Long> {

    List<PreorderBatchItem> findByBatchIdOrderByIdAsc(Long batchId);

    List<PreorderBatchItem> findByBatchIdIn(Collection<Long> batchIds);

    List<PreorderBatchItem> findByProductIdOrderByIdAsc(byte[] productId);

    /** Everything a box put on the shelf. */
    List<PreorderBatchItem> findBySupplyBoxId(Long boxId);

    /** The receipts of the lines of a supply. */
    List<PreorderBatchItem> findByPartOfIdIn(Collection<Long> receipts);

    List<PreorderBatchItem> findBySupplyLineIdIn(Collection<Long> lineIds);

    /**
     * What the batches of the old screen that have no supply still bring. Each row is
     * {@code [productId, variantId, PreorderBatch]}, as in {@link SupplyLineRepository#expected}.
     */
    @Query("select i.productId, i.variantId, b from PreorderBatchItem i, PreorderBatch b where b.id = i.batchId "
            + "and b.status in (com.maxsolch.shop.procurement.domain.PreorderBatch.Status.ORDERED, com.maxsolch.shop.procurement.domain.PreorderBatch.Status.IN_TRANSIT, com.maxsolch.shop.procurement.domain.PreorderBatch.Status.CUSTOMS) "
            + "and not exists (select 1 from Supply s where s.batchId = b.id) order by b.createdAt desc, i.id")
    List<Object[]> expectedWithoutSupply();

    /** Good units whose box came in [from, to); the lines of the old screen came with their whole batch. */
    @Query("select coalesce(sum(i.qtyArrived), 0) from PreorderBatchItem i, PreorderBatch b "
            + "where b.id = i.batchId and b.status = com.maxsolch.shop.procurement.domain.PreorderBatch.Status.ARRIVED "
            + "and coalesce(i.physicalAt, b.arrivedAt) >= :from and coalesce(i.physicalAt, b.arrivedAt) < :to "
            + "and (i.receiptKind is null or i.receiptKind <> com.maxsolch.shop.procurement.domain.PreorderBatchItem.Receipt.DAMAGED)")
    long arrivedBetween(@Param("from") java.time.Instant from, @Param("to") java.time.Instant to);
}
