package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import org.springframework.stereotype.Service;

/**
 * The admin's «Отложить»: more time for the customer to pay. The customer gets no message — it was agreed in the
 * chat, and their order page shows the new deadline. The audit entry is written after the change has committed.
 */
@Service
public class OrderPostpone {

    private final AdminOrderQueries queries;
    private final OrderLifecycle lifecycle;
    private final AdminAuditService audit;

    OrderPostpone(AdminOrderQueries queries, OrderLifecycle lifecycle, AdminAuditService audit) {
        this.queries = queries;
        this.lifecycle = lifecycle;
        this.audit = audit;
    }

    public Order postpone(String id, int days) {
        Order updated = lifecycle.postponePayment(queries.load(id).getId(), days);
        audit.record("ORDER_POSTPONE", "ORDER", id, "ждём оплату ещё " + days + " дн.");
        return updated;
    }
}
