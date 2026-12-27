package com.maxsolch.shop.order.app;

import com.maxsolch.shop.catalog.app.CatalogNames;
import com.maxsolch.shop.order.app.ItemHistoryDto.AdminDto;
import com.maxsolch.shop.order.app.ItemHistoryDto.EntryDto;
import com.maxsolch.shop.order.app.ItemHistoryDto.GroupDto;
import com.maxsolch.shop.order.app.ItemHistoryDto.ReturnedDto;
import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.order.domain.ItemSnapshot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderItemChange;
import com.maxsolch.shop.order.domain.OrderItemHistory;
import com.maxsolch.shop.order.domain.OrderItemHistory.Entry;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.infra.OrderItemChangeRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.translation.domain.ContentLocale;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The history of the order's goods as the order page gets it: null while nothing changed. The customer's copy is
 * filtered here, on the server: no admin names, no slips, no reasons that are the shop's own business, no word
 * about the prize of a sealed case.
 */
@Component
class OrderItemHistoryView {

    private final OrderItemChangeRepository repository;
    private final OrderThumbnails thumbnails;
    private final CatalogNames catalogNames;
    private final OrderReturnsView returns;
    private final Clock clock;

    OrderItemHistoryView(OrderItemChangeRepository repository, OrderThumbnails thumbnails, CatalogNames catalogNames,
                         OrderReturnsView returns, Clock clock) {
        this.repository = repository;
        this.thumbnails = thumbnails;
        this.catalogNames = catalogNames;
        this.returns = returns;
        this.clock = clock;
    }

    @Nullable
    ItemHistoryDto forAdmin(Order order) {
        List<OrderItemChange> changes = repository.findByOrderIdOrderByIdAsc(order.getId());
        if (changes.isEmpty()) {
            return null;
        }
        OrderItemHistory.View view = OrderItemHistory.forAdmin(order, changes);
        List<Long> recent = OrderItemHistory.justAdded(order, changes, clock.instant());
        return view.groups().isEmpty() ? null
                : new ItemHistoryDto(groups(view, ContentLocale.RU, true), view.initialTotalMinor(), List.of(), recent);
    }

    @Nullable
    ItemHistoryDto forCustomer(Order order, String lang) {
        OrderItemHistory.View view = OrderItemHistory.forCustomer(order,
                repository.findByOrderIdOrderByIdAsc(order.getId()));
        List<ReturnedDto> returned = returned(order);
        if (view.groups().isEmpty() && returned.isEmpty()) {
            return null;
        }
        return new ItemHistoryDto(groups(view, lang, false),
                view.groups().isEmpty() ? null : view.initialTotalMinor(), returned, List.of());
    }

    /** Ids (as text) of the orders whose goods are not what was ordered; one query for the whole page. */
    Set<String> changedOf(List<Order> orders) {
        if (orders.isEmpty()) {
            return Set.of();
        }
        Map<String, List<OrderItemChange>> byOrder = repository
                .findByOrderIdInOrderByIdAsc(orders.stream().map(Order::getId).toList()).stream()
                .collect(Collectors.groupingBy(c -> UuidUtil.toString(c.getOrderId())));
        Set<String> changed = new HashSet<>();
        for (Order o : orders) {
            String id = UuidUtil.toString(o.getId());
            if (byOrder.containsKey(id) && !OrderItemHistory.forAdmin(o, byOrder.get(id)).groups().isEmpty()) {
                changed.add(id);
            }
        }
        return changed;
    }

    /** {@link OrderMoney#partlyPaid} with the order's journal; the journal is read only when something is owed. */
    boolean partlyPaid(Order order) {
        return OrderMoney.topUpDueMinor(order) > 0
                && OrderMoney.partlyPaid(order, repository.findByOrderIdOrderByIdAsc(order.getId()));
    }

    private List<GroupDto> groups(OrderItemHistory.View view, String lang, boolean admin) {
        List<ItemSnapshot> goods = view.groups().stream().flatMap(g -> g.entries().stream()).map(Entry::item)
                .filter(Objects::nonNull).toList();
        List<byte[]> productIds = goods.stream().map(ItemSnapshot::getProductId).filter(Objects::nonNull).toList();
        Map<String, String> photos = thumbnails.ofProducts(productIds);
        CatalogNames.ItemNames names = ContentLocale.isTranslated(lang) && !productIds.isEmpty()
                ? catalogNames.orderItemNames(productIds,
                        goods.stream().map(ItemSnapshot::getVariantId).filter(Objects::nonNull).toList(), lang)
                : CatalogNames.ItemNames.EMPTY;
        return view.groups().stream()
                .map(g -> new GroupDto(g.itemId(),
                        g.entries().stream().map(e -> entry(e, photos, names, admin)).toList()))
                .toList();
    }

    private static EntryDto entry(Entry e, Map<String, String> photos, CatalogNames.ItemNames names, boolean admin) {
        ItemSnapshot i = e.item();
        OrderItemChange c = e.source();
        String productId = i.getProductId() == null ? null : UuidUtil.toString(i.getProductId());
        String variantId = i.getVariantId() == null ? null : UuidUtil.toString(i.getVariantId());
        boolean counted = e.kind() == OrderItemChange.Kind.QUANTITY || e.kind() == OrderItemChange.Kind.MERGED_IN;
        boolean showReason = c.getReason() != null && (admin || c.getReason().forCustomer());
        return new EntryDto(e.kind().name(), productId,
                i.getTitle() == null ? null : names.title(productId, i.getTitle()),
                names.variant(variantId, i.getVariantName()),
                productId == null ? null : photos.get(productId),
                i.getPriceMinor(), Boolean.TRUE.equals(i.getGift()),
                e.from(), counted ? e.to() : i.getQuantity() == null ? 1 : i.getQuantity(),
                showReason ? c.getReason().name() : null, c.getCreatedAt(),
                c.getFromOrderId() == null ? null : UuidUtil.toString(c.getFromOrderId()),
                admin ? new AdminDto(c.getAdminName(), c.isCustomerNotified(),
                        c.getTotalBeforeMinor(), c.getTotalAfterMinor()) : null);
    }

    /** What came back, without defects, write-offs and notes. A refused parcel is told by the order's status. */
    private List<ReturnedDto> returned(Order o) {
        boolean any = o.getItems().stream().anyMatch(i -> i.getReturnedQty() > 0 || i.getReturnPendingQty() > 0);
        if (!any || o.getStatus() == OrderStatus.REJECTED || o.getUncollectedMinor() > 0) {
            return List.of();
        }
        // The prize of a sealed case is not in the customer's order: neither is a word about its return.
        Set<Long> secret = !GiftCaseRules.GIFT_CASE_SEALED.equals(o.getGiftCaseStatus()) ? Set.of()
                : o.getItems().stream().filter(OrderItem::isCasePrize).map(OrderItem::getId).collect(Collectors.toSet());
        List<ReturnedDto> out = new ArrayList<>();
        for (OrderReturnsView.ReturnRecordDto r : returns.records(o, items -> Map.of())) {
            if (r.cancelledAt() != null) {
                continue;
            }
            r.lines().stream().filter(l -> !"KEPT".equals(l.outcome()) && !secret.contains(l.itemId()))
                    .map(l -> new ReturnedDto(l.itemId(), l.quantity(), r.createdAt(), r.refundMinor() > 0, r.newOrderId()))
                    .forEach(out::add);
        }
        return out;
    }
}
