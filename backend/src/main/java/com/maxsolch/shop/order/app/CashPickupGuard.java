package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Component;

/**
 * An unpaid «готівкою при отриманні» pickup that gets a Nova Poshta address would be sent with the whole sum as cash on
 * delivery — also when the shop has that switched off ({@link CheckoutSettings#ON_DELIVERY_ENABLED}). Every way an order
 * changes from a pickup to a parcel (the admin's delivery edit, a merge in either direction) asks here.
 */
@Component
class CashPickupGuard {

    private final SettingsService settings;

    CashPickupGuard(SettingsService settings) {
        this.settings = settings;
    }

    /**
     * @param next          the delivery the order is about to get
     * @param incomingMinor money it receives in the same step (a merge joins both orders' money)
     */
    void requireMayBecome(DeliveryMethod next, Order order, long incomingMinor) {
        boolean unpaidCashPickup = order.isPaymentOnDelivery() && OrderMoney.codMinor(order) > 0
                && OrderMoney.refundableMinor(order) + incomingMinor <= 0
                && order.getDeliveryMethod() == DeliveryMethod.PICKUP;
        if (unpaidCashPickup && next == DeliveryMethod.NOVA_POSHTA
                && !settings.get(CheckoutSettings.ON_DELIVERY_ENABLED, false)) {
            throw new DomainException.BadRequest(OrderError.CASH_PICKUP_TO_NP_UNPAID);
        }
    }
}
