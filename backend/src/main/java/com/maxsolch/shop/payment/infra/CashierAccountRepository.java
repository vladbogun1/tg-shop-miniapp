package com.maxsolch.shop.payment.infra;

import com.maxsolch.shop.payment.domain.CashierAccount;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CashierAccountRepository extends JpaRepository<CashierAccount, byte[]> {
}
