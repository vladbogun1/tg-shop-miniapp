package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Component;

/**
 * Nova Poshta already accepted the parcel of this order: the poll may not have moved the order to SHIPPED yet, but
 * what is in the box, where it goes and to whom can no longer change here (the waybill at NP would silently disagree
 * with the order). The address is changed in the NP cabinet then.
 */
@Component
public class ParcelGuard {

    private final OrderShipmentView shipments;

    public ParcelGuard(OrderShipmentView shipments) {
        this.shipments = shipments;
    }

    /** 400 {@code PARCEL_HANDED_OVER} once the active waybill of the order is in Nova Poshta's hands. */
    public void requireNotHandedOver(Order order) {
        if (order.getId() == null) {
            return;
        }
        shipments.forOrder(order.getId())
                .filter(OrderShipmentView.ShipmentBrief::handedOver)
                .ifPresent(s -> {
                    throw new DomainException.BadRequest(OrderError.PARCEL_HANDED_OVER, s.ttn());
                });
    }

    /**
     * Nova Poshta takes the rest of the money when it hands the parcel over, so nobody may pay it online any more:
     * the order left with «наложка» for the rest, or its waybill at NP (the order may not be SHIPPED yet) has one.
     */
    public boolean collectsTheRest(Order order) {
        if (order.getStatus() == OrderStatus.SHIPPED && order.isBalanceOnDelivery()) {
            return true;
        }
        return order.getId() != null && shipments.forOrder(order.getId())
                .filter(s -> s.handedOver() && s.codMinor() > 0).isPresent();
    }

    /**
     * 400 {@code PICKUP_HAS_WAYBILL} while the order has a live waybill the shop made at NP (origin API): it would stay
     * there unpaid and untracked. A typed-in one (MANUAL) is only ours to forget.
     */
    public void requireNoOwnWaybill(Order order) {
        if (order.getId() == null) {
            return;
        }
        shipments.forOrder(order.getId())
                .filter(s -> "API".equals(s.origin()) && !"CANCELLED".equals(s.stage()))
                .ifPresent(s -> {
                    throw new DomainException.BadRequest(OrderError.PICKUP_HAS_WAYBILL, s.ttn());
                });
    }
}
