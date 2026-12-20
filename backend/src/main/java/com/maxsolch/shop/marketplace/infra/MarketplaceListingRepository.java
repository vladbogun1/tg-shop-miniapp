package com.maxsolch.shop.marketplace.infra;

import com.maxsolch.shop.marketplace.domain.MarketplaceListing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MarketplaceListingRepository extends JpaRepository<MarketplaceListing, Long> {

    List<MarketplaceListing> findByAccountIdOrderByIdAsc(long accountId);

    List<MarketplaceListing> findByAccountIdAndExternalItemIdIn(long accountId, Collection<Long> externalItemIds);

    Optional<MarketplaceListing> findByAccountIdAndExternalItemId(long accountId, long externalItemId);

    Optional<MarketplaceListing> findByAccountIdAndSkuKey(long accountId, String skuKey);

    boolean existsByAccountId(long accountId);
}
