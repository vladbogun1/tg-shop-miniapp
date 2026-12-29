package com.maxsolch.shop.delivery.infra;

import com.maxsolch.shop.delivery.domain.NpSaveAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface NpSaveAttemptRepository extends JpaRepository<NpSaveAttempt, byte[]> {

    List<NpSaveAttempt> findByAccountIdAndSentAtAfter(byte[] accountId, Instant since);

    @Modifying
    @Query("delete from NpSaveAttempt a where a.orderId = :order")
    void forget(@Param("order") byte[] orderId);

    @Modifying
    @Query("delete from NpSaveAttempt a where a.sentAt <= :before")
    void forgetOlder(@Param("before") Instant before);
}
