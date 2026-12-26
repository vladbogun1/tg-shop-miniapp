package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoney;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/** The admin's «Заменить» and «Убрать»: the scenario, then its audit entry (like {@link AdminOrders}). */
@Service
public class AdminOrderItems {

    private final AdminOrderQueries queries;
    private final OrderItemSwap swap;
    private final OrderOnlinePayments payments;
    private final AdminAuditService audit;

    public AdminOrderItems(AdminOrderQueries queries, OrderItemSwap swap, OrderOnlinePayments payments,
                           AdminAuditService audit) {
        this.payments = payments;
        this.queries = queries;
        this.swap = swap;
        this.audit = audit;
    }

    public Order replace(String id, long itemId, OrderItemSwap.NewGoods goods, OrderItemSwap.Note note) {
        OrderChange r = swap.replace(queries.load(id).getId(), itemId, goods, note, audit.currentAdminName());
        audit.record("ORDER_ITEM_REPLACE", "ORDER", id, r.auditDetails());
        return withoutOutdatedInvoices(r.order());
    }

    /** {@code replacedBy}: the line already in the order that takes the place of the removed one; null = just remove. */
    public Order remove(String id, long itemId, @Nullable Long replacedBy, OrderItemSwap.Note note) {
        OrderChange r = swap.remove(queries.load(id).getId(), itemId, replacedBy, note, audit.currentAdminName());
        audit.record(replacedBy == null ? "ORDER_ITEM_REMOVE" : "ORDER_ITEM_REPLACE", "ORDER", id, r.auditDetails());
        return withoutOutdatedInvoices(r.order());
    }

    /** Committed already: the customer must not pay the sum the order had before. */
    private Order withoutOutdatedInvoices(Order order) {
        payments.closeOutdatedInvoices(order.getId(), OrderMoney.amountDueMinor(order));
        return order;
    }
}
