package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.SupplyLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface SupplyLineRepository extends JpaRepository<SupplyLine, Long> {

    List<SupplyLine> findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(long supplyId);

    List<SupplyLine> findByParentIdOrderById(long parentId);

    List<SupplyLine> findByParentIdIn(java.util.Collection<Long> parentIds);

    List<SupplyLine> findBySupplyIdIn(java.util.Collection<Long> supplyIds);

    /**
     * What the fixed supplies still have to bring, newest first: {@code [productId, variantId, PreorderBatch]}. After
     * the first box the batch of the accounting is ARRIVED and the rest is known only here. A fixed supply with an
     * arrived batch was received by the previous version of the shop: nothing is expected from it.
     */
    @Query("select l.productId, l.variantId, b from SupplyLine l, Supply s, PreorderBatch b "
            + "where s.id = l.supplyId and b.id = s.batchId and s.deletedAt is null and l.productId is not null "
            + "and l.state = com.maxsolch.shop.procurement.domain.SupplyLine.State.ACTIVE "
            + "and coalesce(l.qtyOrdered, 0) > l.qtyReceived + l.qtyReplaced + l.qtyClosed "
            + "and ((s.phase = com.maxsolch.shop.procurement.domain.Supply.Phase.FIXED and b.status in "
            + "(com.maxsolch.shop.procurement.domain.PreorderBatch.Status.ORDERED, com.maxsolch.shop.procurement.domain.PreorderBatch.Status.IN_TRANSIT, com.maxsolch.shop.procurement.domain.PreorderBatch.Status.CUSTOMS)) "
            + "or (s.phase = com.maxsolch.shop.procurement.domain.Supply.Phase.PARTIAL "
            + "and b.status = com.maxsolch.shop.procurement.domain.PreorderBatch.Status.ARRIVED)) "
            + "order by b.createdAt desc, l.id")
    List<Object[]> expected();
}
