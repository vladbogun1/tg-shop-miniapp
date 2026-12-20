package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceOrder;
import com.maxsolch.shop.marketplace.infra.MarketplaceOrderRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The shadow journal of Rozetka orders for the admin: newest first, conflicts can be filtered. */
@Service
public class ShadowOrders {

    static final int MAX_LIMIT = 200;

    public record ShadowOrderLine(long purchaseId, long itemId, String title, int quantity, long priceMinor, @Nullable Long listingId) {
    }

    public record ShadowOrderRow(long id, long externalOrderId, int status, @Nullable Integer statusGroup, long totalMinor, String state,
                      @Nullable String conflictReason, @Nullable LocalDateTime createdAt, @Nullable LocalDateTime changedAt, List<ShadowOrderLine> lines) {
    }

    private final MarketplaceAccountWrites accounts;
    private final MarketplaceOrderRepository orders;

    public ShadowOrders(MarketplaceAccountWrites accounts, MarketplaceOrderRepository orders) {
        this.accounts = accounts;
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public List<ShadowOrderRow> list(String state, int limit) {
        MarketplaceAccount account = accounts.find(MarketplaceAccounts.CHANNEL).orElse(null);
        if (account == null) {
            return List.of();
        }
        String filter = state == null || state.isBlank() ? null : state.trim().toUpperCase();
        List<MarketplaceOrder> page = orders.findPage(account.getId(), filter,
                PageRequest.of(0, Math.max(1, Math.min(limit, MAX_LIMIT))));
        if (page.isEmpty()) {
            return List.of();
        }
        Map<Long, MarketplaceOrder> withItems = orders.findItemsOf(page.stream().map(MarketplaceOrder::getId).toList())
                .stream().collect(Collectors.toMap(MarketplaceOrder::getId, Function.identity(), (a, b) -> a));
        return page.stream().map(o -> row(withItems.getOrDefault(o.getId(), o))).toList();
    }

    private static ShadowOrderRow row(MarketplaceOrder o) {
        List<ShadowOrderLine> lines = o.getItems().stream()
                .sorted(Comparator.comparingLong(i -> i.getExternalPurchaseId()))
                .map(i -> new ShadowOrderLine(i.getExternalPurchaseId(), i.getExternalItemId(), i.getTitle(), i.getQuantity(),
                        i.getPriceMinor(), i.getListingId()))
                .toList();
        return new ShadowOrderRow(o.getId(), o.getExternalOrderId(), o.getExternalStatus(), o.getExternalStatusGroup(),
                o.getTotalMinor(), o.getState(), o.getConflictReason(), o.getExternalCreatedAt(),
                o.getExternalUpdatedAt(), lines);
    }
}
