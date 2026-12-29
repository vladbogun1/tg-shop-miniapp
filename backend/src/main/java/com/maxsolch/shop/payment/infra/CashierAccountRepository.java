package com.maxsolch.shop.payment.infra;

import com.maxsolch.shop.payment.domain.CashierAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CashierAccountRepository extends JpaRepository<CashierAccount, byte[]> {

    /** Issuing an invoice and changing the token run one after another ({@code CashierInvoices}). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CashierAccount a where a.sellerId = :id")
    Optional<CashierAccount> findLocked(@Param("id") byte[] id);
}
