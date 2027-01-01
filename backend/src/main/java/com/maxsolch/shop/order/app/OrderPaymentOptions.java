package com.maxsolch.shop.order.app;

import java.util.Optional;

/**
 * The payment options on offer at checkout, as the order needs them for its snapshot. Declared by the order module,
 * implemented by {@code payment} (which owns the options).
 */
public interface OrderPaymentOptions {

    /** {@link Option#kind()} of «оплата при отриманні»: nothing online, the whole sum when the goods are handed over. */
    String KIND_ON_DELIVERY = "ON_DELIVERY";

    /** An option that is still on offer; empty for an unknown or switched-off one. */
    Optional<Option> findActive(byte[] id);

    /** The first active option paid online that this delivery allows, in checkout order (never «при отриманні»). */
    Optional<Option> firstActive(String deliveryKey);

    /**
     * The option paid online with exactly this prepayment (0 = the whole total), also a switched-off one: an admin
     * may put an order on it.
     */
    Optional<Option> findOnline(long prepaymentMinor);

    /**
     * «Готівкою при отриманні» at a pickup: an {@link #KIND_ON_DELIVERY} option offered for PICKUP and nothing else.
     * Its own on/off switch is the option itself. Any other «при отриманні» option (no list or a mixed one) is Nova
     * Poshta's cash on delivery, under {@link CheckoutSettings#ON_DELIVERY_ENABLED}, and never fits a pickup.
     */
    static boolean isPickupCash(String kind, String deliveryMethods) {
        return KIND_ON_DELIVERY.equals(kind) && deliveryMethods != null
                && CheckoutDelivery.PICKUP_KEY.equalsIgnoreCase(deliveryMethods.trim());
    }

    /**
     * @param kind            null = paid online (in full or a prepayment); {@link #KIND_ON_DELIVERY}
     * @param deliveryMethods CSV of WAREHOUSE, POSTOMAT, DOORS, PICKUP it is offered for; null = all
     */
    record Option(byte[] id, String title, boolean requiresPrepayment, long prepaymentMinor,
                  String kind, String deliveryMethods) {

        public Option(byte[] id, String title, boolean requiresPrepayment, long prepaymentMinor) {
            this(id, title, requiresPrepayment, prepaymentMinor, null, null);
        }

        public boolean onDelivery() {
            return KIND_ON_DELIVERY.equals(kind);
        }

        public boolean pickupCash() {
            return isPickupCash(kind, deliveryMethods);
        }

        /** Whether it may be chosen for this delivery key (WAREHOUSE / POSTOMAT / DOORS / PICKUP). */
        public boolean allowsDelivery(String deliveryKey) {
            if (deliveryMethods == null || deliveryMethods.isBlank()) {
                return true;
            }
            for (String m : deliveryMethods.split(",")) {
                if (m.trim().equalsIgnoreCase(deliveryKey)) {
                    return true;
                }
            }
            return false;
        }
    }
}
