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
}
