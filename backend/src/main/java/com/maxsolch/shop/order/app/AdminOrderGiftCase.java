package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import org.springframework.stereotype.Service;

/** The admin's «Убрать» at the gift case of an order: the scenario, then its audit entry (like {@link AdminOrderItems}). */
@Service
public class AdminOrderGiftCase {

    private final AdminOrderQueries queries;
    private final OrderGiftCases giftCases;
    private final AdminAuditService audit;

    public AdminOrderGiftCase(AdminOrderQueries queries, OrderGiftCases giftCases, AdminAuditService audit) {
        this.queries = queries;
        this.giftCases = giftCases;
        this.audit = audit;
    }

    public Order withdraw(String id) {
        OrderGiftCases.Withdrawn r = giftCases.withdrawGiftCase(queries.load(id).getId());
        audit.record("ORDER_GIFT_CASE_REMOVE", "ORDER", id, "убран кейс " + r.tier()
                + (r.promoCode() == null ? "" : ", промокод " + r.promoCode() + " отключён"));
        return r.order();
    }
}
