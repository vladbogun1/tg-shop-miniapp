package com.maxsolch.shop.order.app;

import com.maxsolch.shop.customer.app.CustomerFlags;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.infra.OrderGuardStore;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

/**
 * Which payment options this buyer may choose. A buyer marked «проблемный покупатель» pays the whole order online:
 * a prepayment with the rest cash on delivery (or all of it on delivery) is how the shop got burnt, so it is refused here (the apps hide that
 * option already; this is the server's word on it).
 */
@Component
public class PaymentEligibility {

    private final CustomerFlags flags;
    private final OrderPaymentOptions options;
    private final OrderGuardStore orders;

    public PaymentEligibility(CustomerFlags flags, OrderPaymentOptions options, OrderGuardStore orders) {
        this.flags = flags;
        this.options = options;
        this.orders = orders;
    }

    /**
     * 400 {@code ONLINE_PAYMENT_ONLY} when a marked buyer chose a prepayment option or «оплата при отриманні». A missing, malformed or
     * unknown option is left to {@link Checkout} and its own errors.
     */
    public void requireAllowed(long userId, String paymentOptionId) {
        if (paymentOptionId == null || paymentOptionId.isBlank() || !flags.onlinePaymentOnly(userId)) {
            return;
        }
        byte[] id;
        try {
            id = UuidUtil.toBytes(paymentOptionId.trim());
        } catch (IllegalArgumentException e) {
            return;
        }
        options.findActive(id)
                .filter(o -> o.requiresPrepayment() || o.onDelivery())
                .ifPresent(o -> {
                    throw new DomainException.BadRequest(OrderError.ONLINE_PAYMENT_ONLY);
                });
    }

    /**
     * The same for a customer who is not signed in: a marked buyer who signed out is known by the phone of their
     * earlier orders. 400 {@code GUEST_FULL_PAYMENT_ONLY}; the reason is not told, as with the mark itself.
     */
    public void requireGuestAllowed(String phone, OrderPaymentOptions.Option option) {
        if ((option.requiresPrepayment() || option.onDelivery())
                && orders.orderedWithPhone(flags.markedIds(), OrderGuest.phoneKey(phone))) {
            throw new DomainException.BadRequest(OrderError.GUEST_FULL_PAYMENT_ONLY);
        }
    }
}
