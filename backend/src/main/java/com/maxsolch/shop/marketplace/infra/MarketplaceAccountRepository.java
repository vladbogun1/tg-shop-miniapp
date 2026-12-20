package com.maxsolch.shop.marketplace.infra;

import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MarketplaceAccountRepository extends JpaRepository<MarketplaceAccount, Long> {

    Optional<MarketplaceAccount> findByChannel(String channel);

    List<MarketplaceAccount> findByModeNot(MarketplaceMode mode);
}
