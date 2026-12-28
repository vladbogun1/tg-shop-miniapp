package com.maxsolch.shop.delivery.infra;

import com.maxsolch.shop.delivery.domain.NpAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface NpAccountRepository extends JpaRepository<NpAccount, byte[]> {

    List<NpAccount> findAllByOrderByCreatedAtAsc();

    Optional<NpAccount> findByCreatingTrue();

    /** The row as it is now, held until the transaction ends: picking, closing and deleting wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from NpAccount a where a.id = :id")
    Optional<NpAccount> findLocked(@Param("id") byte[] id);

    /** Before {@link #setCreating}: the unique key allows one at a time. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update NpAccount a set a.creating = null where a.creating = true")
    void clearCreating();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update NpAccount a set a.creating = true where a.id = :id")
    void setCreating(@Param("id") byte[] id);
}
