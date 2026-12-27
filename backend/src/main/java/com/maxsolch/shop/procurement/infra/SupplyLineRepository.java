package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.SupplyLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SupplyLineRepository extends JpaRepository<SupplyLine, Long> {

    List<SupplyLine> findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(long supplyId);

    List<SupplyLine> findBySupplyIdIn(java.util.Collection<Long> supplyIds);
}
