package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.SellerChangeBlocker;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.CashierAccountRepository;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.SellerReadiness;
import com.maxsolch.shop.seller.domain.SellerRule;
import org.springframework.stereotype.Component;

/** The money side of a legal seller: its cashier must work, and an order paid in it stays with it. */
@Component
class CashierSellerRules implements SellerReadiness, SellerChangeBlocker {

    private final Cashiers cashiers;
    private final CashierAccountRepository accounts;
    private final PaymentInvoiceRepository invoices;

    CashierSellerRules(Cashiers cashiers, CashierAccountRepository accounts, PaymentInvoiceRepository invoices) {
        this.cashiers = cashiers;
        this.accounts = accounts;
        this.invoices = invoices;
    }

    /** Under the split a seller needs its own cashier: the money of its orders is its turnover. */
    @Override
    public String notReady(String sellerId, SellerRule rule) {
        if (!accounts.existsById(UuidUtil.toBytes(sellerId))) {
            return rule == SellerRule.TURNOVER ? "касса monobank: своей нет" : null;
        }
        // The server may have no token at all: then the shop takes no online payments from anybody.
        boolean broken = !cashiers.forSeller(sellerId).api().isEnabled();
        return broken && (rule == SellerRule.TURNOVER || cashiers.anyEnabled()) ? "касса monobank: нет рабочего токена" : null;
    }

    /** Money taken by a cashier the new seller does not use would be one seller's income for another's sale. */
    @Override
    public String blocked(Order order, String toSellerId) {
        Cashiers.Cashier to = cashiers.forSeller(toSellerId);
        return invoices.findByOrderIdOrderByCreatedAtDesc(order.getId()).stream()
                .filter(i -> !to.issued(i))
                .filter(i -> i.isOpen() || i.getAppliedAt() != null && i.getAmountMinor() > i.getRefundedMinor())
                .findFirst()
                .map(CashierSellerRules::reason)
                .orElse(null);
    }

    private static String reason(PaymentInvoice i) {
        return i.getAppliedAt() != null ? "он уже оплачен через кассу прежнего ФОПа"
                : "у покупателя открыта страница оплаты прежнего ФОПа";
    }
}
