package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.customer.domain.WebLoginConfirmed;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.platform.tx.OnCommitted;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Tells {@link AdOrders} what happened. Losing an event is harmless ({@link MarketingJobs#reconcile} looks at the recent
 * customers of ads again), so a failure here never reaches the customer who is ordering.
 */
@Slf4j
@Component
class AdOrderListener {

    private final AdOrders ads;

    AdOrderListener(AdOrders ads) {
        this.ads = ads;
    }

    @OnCommitted
    public void onLoginConfirmed(WebLoginConfirmed e) {
        quietly("login", () -> ads.loginConfirmed(e.loginId(), e.telegramUserId()));
    }

    @OnCommitted
    public void onCreated(OrderEvents.Created e) {
        quietly("order created", () -> ads.sync(e.orderId()));
    }

    @OnCommitted
    public void onPaymentReceived(OrderEvents.PaymentReceived e) {
        quietly("payment", () -> ads.sync(e.orderId()));
    }

    /** Money marked by hand arrives as an edit. */
    @OnCommitted
    public void onEdited(OrderEvents.Edited e) {
        quietly("order edited", () -> ads.sync(e.orderId()));
    }

    /** Cash on delivery is booked when the order is delivered. */
    @OnCommitted
    public void onStatusChanged(OrderEvents.StatusChanged e) {
        quietly("order status", () -> ads.sync(e.orderId()));
    }

    @OnCommitted
    public void onMerged(OrderEvents.Merged e) {
        quietly("orders merged", () -> ads.merged(e.targetId(), e.sourceId()));
    }

    private static void quietly(String what, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("Ad attribution failed on {}: {}", what, e.toString());
        }
    }
}
