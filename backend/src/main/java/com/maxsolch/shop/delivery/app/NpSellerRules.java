package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.OrderShipment;
import com.maxsolch.shop.delivery.infra.OrderShipmentRepository;
import com.maxsolch.shop.order.app.SellerChangeBlocker;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.SellerReadiness;
import com.maxsolch.shop.seller.domain.SellerRule;
import org.springframework.stereotype.Component;

/** The Nova Poshta side of a legal seller: its cabinet must work, and an order with a waybill stays with it. */
@Component
class NpSellerRules implements SellerReadiness, SellerChangeBlocker {

    private final NpAccounts accounts;
    private final OrderShipmentRepository shipments;
    private final SaveAttempts attempts;

    NpSellerRules(NpAccounts accounts, OrderShipmentRepository shipments, SaveAttempts attempts) {
        this.accounts = accounts;
        this.shipments = shipments;
        this.attempts = attempts;
    }

    @Override
    public String notReady(String sellerId, SellerRule rule) {
        String why = accounts.notReady(UuidUtil.toBytes(sellerId));
        return why == null ? null : "кабинет Новой почты: " + why;
    }

    @Override
    public String blocked(Order order, String toSellerId) {
        OrderShipment active = shipments.findFirstByOrderIdAndActiveTrueOrderByCreatedAtDesc(order.getId()).orElse(null);
        if (active != null && OrderShipment.ORIGIN_API.equals(active.getOrigin())) {
            return "по нему уже есть ТТН " + active.getTtn() + " — сначала удалите её";
        }
        if (attempts.of(order.getId()).isPresent()) {
            return "Новая почта не ответила на создание ТТН, и она могла появиться — нажмите «Упаковано» ещё раз, чтобы найти её";
        }
        NpAccount to = accounts.row(UuidUtil.toBytes(toSellerId));
        return to.isClosed() ? "кабинет «" + to.getName() + "» закрыт" : null;
    }
}
