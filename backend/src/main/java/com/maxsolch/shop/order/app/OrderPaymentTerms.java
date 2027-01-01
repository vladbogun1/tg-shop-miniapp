package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.PaymentTerms;
import org.springframework.stereotype.Service;

/**
 * «Изменить оплату» of a placed order: the rest online, a sum of the admin's choice online, or the rest on delivery.
 * The open payment page is closed first (the bank must not take the old sum), then the order changes, then the audit
 * entry is written. A customer with money still due online hears about it from {@link TopUpNoticeJobs}, anybody else
 * from the edit itself ({@link CustomerNews}).
 */
@Service
public class OrderPaymentTerms {

    private final AdminOrderQueries queries;
    private final OrderPaymentTermsChange change;
    private final OrderOnlinePayments payments;
    private final AdminAuditService audit;

    OrderPaymentTerms(AdminOrderQueries queries, OrderPaymentTermsChange change, OrderOnlinePayments payments,
                      AdminAuditService audit) {
        this.queries = queries;
        this.change = change;
        this.payments = payments;
        this.audit = audit;
    }

    public Order choose(String id, PaymentTerms.Choice choice, long seenReceivedMinor) {
        byte[] orderId = queries.load(id).getId();
        OrderPaymentTermsChange.Applied applied =
                payments.changingSum(orderId, () -> change.apply(orderId, choice, seenReceivedMinor));
        audit.record("ORDER_PAYMENT_TERMS", "ORDER", id, applied.audit());
        return applied.order();
    }
}
