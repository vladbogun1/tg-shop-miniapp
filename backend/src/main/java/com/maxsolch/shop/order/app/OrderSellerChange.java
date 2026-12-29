package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderTransitions;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import com.maxsolch.shop.seller.domain.Seller;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/** One order handed over in one transaction, under its lock; {@link OrderSellers} closes the payment pages before. */
@Component
class OrderSellerChange {

    private final OrderRepository orders;
    private final OrderOps ops;
    private final Sellers sellers;
    private final List<SellerChangeBlocker> blockers;
    private final DomainEvents events;
    private final AdminAuditService audit;

    OrderSellerChange(OrderRepository orders, OrderOps ops, Sellers sellers, List<SellerChangeBlocker> blockers,
                      DomainEvents events, AdminAuditService audit) {
        this.orders = orders;
        this.ops = ops;
        this.sellers = sellers;
        this.blockers = blockers;
        this.events = events;
        this.audit = audit;
    }

    /** @param expected whose the order must still be; null = whoever's it is */
    @Transactional
    public Order handOver(byte[] orderId, @Nullable Seller expected, Seller to) {
        Order order = ops.lock(orderId);
        Seller from = sellers.of(order.getSellerId());
        if (expected != null && !from.id().equals(expected.id())) {
            throw new DomainException.BadRequest(OrderError.SELLER_CHANGE_BLOCKED, "его только что передали другому ФОПу");
        }
        if (from.id().equals(to.id())) {
            return order;
        }
        if (!OrderTransitions.isOpen(order) || order.getArchivedAt() != null) {
            throw new DomainException.BadRequest(OrderError.SELLER_CHANGE_NOT_OPEN);
        }
        blockers.stream().map(b -> b.blocked(order, to.id())).filter(Objects::nonNull).findFirst().ifPresent(why -> {
            throw new DomainException.BadRequest(OrderError.SELLER_CHANGE_BLOCKED, why);
        });
        order.sellThrough(UuidUtil.toBytes(to.id()));
        Order saved = orders.save(order);
        audit.record("ORDER_SELLER", "ORDER", UuidUtil.toString(orderId),
                "ФОП заказа: «" + from.name() + "» → «" + to.name() + "»");
        events.publish(OrderEvents.Edited.silent(orderId));
        return saved;
    }
}
