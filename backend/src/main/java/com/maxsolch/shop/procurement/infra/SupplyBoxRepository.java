package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.SupplyBox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Boxes are read and changed under the lock of their supply. */
public interface SupplyBoxRepository extends JpaRepository<SupplyBox, Long> {

    List<SupplyBox> findBySupplyIdOrderByBoxNo(long supplyId);

    List<SupplyBox> findBySupplyIdIn(java.util.Collection<Long> supplyIds);
}
