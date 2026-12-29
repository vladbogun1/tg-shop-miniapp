package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.BatchExpense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface BatchExpenseRepository extends JpaRepository<BatchExpense, Long> {

    List<BatchExpense> findByBatchIdOrderByIdAsc(Long batchId);

    List<BatchExpense> findByBatchItemIdIn(Collection<Long> batchItemIds);

    /** Batches with a bill of the delivery to us; what a supplier took on the order itself is not it. */
    @Query("select e.batchId from BatchExpense e where e.batchId in :batchIds and e.kind = 'FREIGHT' and e.amountMinor > 0 and e.supplySourceKey is null")
    Set<Long> billed(@Param("batchIds") Collection<Long> batchIds);
}
