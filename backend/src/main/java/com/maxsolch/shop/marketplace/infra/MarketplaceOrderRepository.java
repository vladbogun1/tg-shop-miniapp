package com.maxsolch.shop.marketplace.infra;

import com.maxsolch.shop.marketplace.domain.MarketplaceOrder;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MarketplaceOrderRepository extends JpaRepository<MarketplaceOrder, Long> {

    @Query("select distinct o from MarketplaceOrder o left join fetch o.items "
            + "where o.accountId = :account and o.externalOrderId in :ids")
    List<MarketplaceOrder> findWithItems(@Param("account") long accountId, @Param("ids") Collection<Long> externalOrderIds);

    /** Newest first; the items are read by {@link #findItemsOf} (a fetch join and a page do not mix). */
    @Query("select o from MarketplaceOrder o where o.accountId = :account "
            + "and (:state is null or o.state = :state) order by o.externalCreatedAt desc, o.id desc")
    List<MarketplaceOrder> findPage(@Param("account") long accountId, @Param("state") String state, Pageable page);

    @Query("select distinct o from MarketplaceOrder o left join fetch o.items where o.id in :ids")
    List<MarketplaceOrder> findItemsOf(@Param("ids") Collection<Long> ids);

    long countByAccountIdAndState(long accountId, String state);
}
