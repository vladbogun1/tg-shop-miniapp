package com.maxsolch.shop.customer.infra;

import com.maxsolch.shop.customer.domain.CustomerFlag;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface CustomerFlagRepository extends JpaRepository<CustomerFlag, Long> {

    @Query("select f.telegramUserId from CustomerFlag f")
    List<Long> markedIds();
}
