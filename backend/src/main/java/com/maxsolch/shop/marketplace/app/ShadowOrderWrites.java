package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.MarketplaceListing;
import com.maxsolch.shop.marketplace.domain.MarketplaceOrder;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.domain.ShadowReview;
import com.maxsolch.shop.marketplace.infra.MarketplaceListingRepository;
import com.maxsolch.shop.marketplace.infra.MarketplaceOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One page of Rozetka orders into the shadow journal, in one transaction: a page is either written whole or not at
 * all, so the poll cursor moves only after every page of a run is in. Reading the same order again is harmless (the
 * snapshot hash makes it a no-op). An order without any of our linked items is skipped (a shared cabinet).
 * Nothing outside the marketplace tables is touched: no order, stock or notification.
 */
@Service
public class ShadowOrderWrites {

    private final MarketplaceOrderRepository orders;
    private final MarketplaceListingRepository listings;
    private final Clock clock;

    public ShadowOrderWrites(MarketplaceOrderRepository orders, MarketplaceListingRepository listings, Clock clock) {
        this.orders = orders;
        this.listings = listings;
        this.clock = clock;
    }

    /** @return how many orders are new or changed */
    @Transactional
    public int apply(long accountId, List<RozetkaGateway.Order> page) {
        if (page.isEmpty()) {
            return 0;
        }
        Set<Long> itemIds = new HashSet<>();
        page.forEach(o -> o.purchases().forEach(p -> itemIds.add(p.itemId())));
        Map<Long, ShadowReview.ListingRef> refs = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (MarketplaceListing l : listings.findByAccountIdAndExternalItemIdIn(accountId, itemIds)) {
                refs.put(l.getExternalItemId(), new ShadowReview.ListingRef(l.getId(), l.active()));
            }
        }
        Map<Long, MarketplaceOrder> known = new HashMap<>();
        for (MarketplaceOrder o : orders.findWithItems(accountId, page.stream().map(RozetkaGateway.Order::id).toList())) {
            known.put(o.getExternalOrderId(), o);
        }
        Instant now = clock.instant();
        int changed = 0;
        for (RozetkaGateway.Order o : page) {
            if (!known.containsKey(o.id()) && !ShadowReview.ours(o, refs)) {
                continue; // another seller's order in a shared cabinet: nothing of it is stored
            }
            MarketplaceOrder row = known.computeIfAbsent(o.id(), id -> MarketplaceOrder.seen(accountId, id, now));
            if (row.take(o, ShadowReview.of(o, refs), now)) {
                changed++;
            }
            orders.save(row);
        }
        return changed;
    }
}
