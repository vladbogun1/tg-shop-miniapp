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

    /** Whatever may wait for people: not received yet, or with something left of it: things put aside, a bill that has not come. */
    @Query(value = "select s.* from supplies s where s.deleted_at is null and (s.phase in ('REVIEW', 'FIXED', 'PARTIAL') "
            + "or s.phase = 'RECEIVED' and (not s.freight_closed and (s.freight_state = 'WAITING' "
            + "or s.freight_state in ('UNKNOWN', 'INVOICED') and coalesce(json_unquote(json_extract(s.details, '$.legacy')), '') <> 'true' and not exists (select 1 from batch_expenses e "
            + "where e.batch_id = s.batch_id and s.freight_state = 'INVOICED' and e.kind = 'FREIGHT' and e.amount_minor > 0 and e.supply_source_key is null)) or exists (select 1 from supply_boxes b "
            + "where b.supply_id = s.id and b.state = 'POSTED' and json_length(b.discrepancies, '$.items') > 0))) order by s.id desc", nativeQuery = true)
    java.util.List<Supply> unfinished();

    /** The supply these very files were already uploaded to; a deleted, cancelled or merged one does not count. */
    @Query("select s from Supply s where s.inputHash = :hash and s.deletedAt is null and s.phase not in "
            + "(com.maxsolch.shop.procurement.domain.Supply.Phase.CANCELLED, com.maxsolch.shop.procurement.domain.Supply.Phase.MERGED)")
    Optional<Supply> liveByInput(@Param("hash") byte[] hash);
}
