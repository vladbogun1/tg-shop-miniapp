package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.SupplyDocument;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SupplyDocumentRepository extends JpaRepository<SupplyDocument, Long> {

    @Query("select d.id from SupplyDocument d where d.readingActive = true order by d.id")
    List<Long> beingRead();

    @Query("select d.supplyId from SupplyDocument d where d.id = :id")
    Optional<Long> supplyOf(@Param("id") long id);

    List<SupplyDocument> findBySupplyIdOrderById(long supplyId);


    /** After the lock of the supply: a plain read could still see the state from before the wait. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from SupplyDocument d where d.supplyId = :supplyId order by d.id")
    List<SupplyDocument> lockOf(@Param("supplyId") long supplyId);
}
