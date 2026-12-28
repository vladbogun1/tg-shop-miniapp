package com.maxsolch.shop.procurement.infra;

import com.maxsolch.shop.procurement.domain.Supply;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SupplyRepository extends JpaRepository<Supply, Long> {

    /** The first lock of every command: whatever belongs to a supply is changed only under it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Supply s where s.id = :id")
    Optional<Supply> lockById(@Param("id") long id);

    Optional<Supply> findByBatchId(long batchId);

    /** The AI prepares cards for them. */
    @Query(value = "select id from supplies where deleted_at is null and phase not in ('CANCELLED', 'MERGED') "
            + "and json_extract(details, '$.cards.busy') = true order by id", nativeQuery = true)
    java.util.List<Long> withBusyCards();

    /** The supply these very files were already uploaded to; a deleted, cancelled or merged one does not count. */
    @Query("select s from Supply s where s.inputHash = :hash and s.deletedAt is null and s.phase not in "
            + "(com.maxsolch.shop.procurement.domain.Supply.Phase.CANCELLED, com.maxsolch.shop.procurement.domain.Supply.Phase.MERGED)")
    Optional<Supply> liveByInput(@Param("hash") byte[] hash);
}
