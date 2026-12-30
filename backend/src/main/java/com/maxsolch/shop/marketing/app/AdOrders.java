package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.marketing.domain.AdTouch;
import com.maxsolch.shop.marketing.domain.OrderAttribution;
import com.maxsolch.shop.marketing.infra.AdTouchStore;
import com.maxsolch.shop.marketing.infra.OrderAttributionStore;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Which ad an order came from: the customer's last ad visit of the 7 days before it. An order placed without signing in
 * has no customer to look visits up by, so the browser that placed it names its visit ({@link #guestOrdered}).
 * {@link #sync} can be repeated any number of times, so the listeners may lose an event and the reconciliation finishes
 * their work. Own transactions: the callers run after the order's commit.
 */
@Service
public class AdOrders {

    /** A bit over the attribution window: whose orders the reconciliation looks at again. */
    static final Duration RECONCILE = AdTouch.ATTRIBUTION_WINDOW.plusDays(1);

    private final OrderAttributionStore store;
    private final AdTouchStore touches;
    private final OrderLookup orders;
    private final AdPurchases purchases;
    private final Clock clock;

    AdOrders(OrderAttributionStore store, AdTouchStore touches, OrderLookup orders, AdPurchases purchases, Clock clock) {
        this.store = store;
        this.touches = touches;
        this.orders = orders;
        this.purchases = purchases;
        this.clock = clock;
    }

    /** Marks the order if an ad brought it, and queues its purchase for TikTok once it is paid. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sync(byte[] orderId) {
        orders.find(orderId).ifPresent(this::sync);
    }

    /**
     * The browser of this visit placed the order without signing in. Both keys are random and known only to that browser;
     * a visit that cannot have brought the order is ignored. Joins the caller's transaction: a refusal that came in the
     * same message has to be seen here.
     */
    @Transactional
    public void guestOrdered(AdTouch touch, byte[] orderId) {
        orders.find(orderId).filter(o -> o.isGuest() && !withoutAd(o) && touch.covers(o.getCreatedAt()))
                .ifPresent(o -> purchases.queue(o, store.of(orderId).orElseGet(() -> mark(o, touch))));
    }

    /** Two orders became one: the target keeps its own mark, otherwise takes the one of the order merged into it. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void merged(byte[] targetId, byte[] sourceId) {
        Order target = orders.get(targetId);
        store.of(sourceId).ifPresent(a -> store.insert(a.inheritedBy(targetId, target.getCreatedAt())));
        sync(target);
    }

    /** The person confirmed the sign-in in the bot: the visit that started it is theirs. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void loginConfirmed(byte[] loginId, long userId) {
        touches.bindByLogin(loginId, userId, clock.instant().truncatedTo(ChronoUnit.SECONDS));
    }

    List<Long> recentCustomers() {
        return touches.usersSince(clock.instant().minus(RECONCILE));
    }

    /** Marked orders whose payment may have been missed; the only way to find those placed without signing in. */
    List<byte[]> recentlyMarked() {
        return store.orderedSince(clock.instant().minus(RECONCILE));
    }

    /** Re-checks the recent orders of one customer who came from an ad. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reconcile(long userId) {
        Instant since = clock.instant().minus(RECONCILE);
        orders.ofUser(userId).stream().filter(o -> o.getCreatedAt().isAfter(since)).forEach(this::sync);
    }

    private void sync(Order order) {
        if (withoutAd(order)) {
            return;
        }
        OrderAttribution mark = store.of(order.getId()).orElseGet(() -> attribute(order));
        if (mark != null) {
            purchases.queue(order, mark);
        }
    }

    /** An order typed in by an admin, or the replacement of an exchange, was not brought by an ad. */
    private static boolean withoutAd(Order order) {
        return order.getSource() == OrderSource.ADMIN || order.getExchangeOfOrderId() != null;
    }

    private OrderAttribution attribute(Order order) {
        if (order.getUserId() == null) {
            return null;
        }
        Instant at = order.getCreatedAt();
        return touches.lastOf(order.getUserId(), at.minus(AdTouch.ATTRIBUTION_WINDOW), at)
                .map(touch -> mark(order, touch)).orElse(null);
    }

    private OrderAttribution mark(Order order, AdTouch touch) {
        OrderAttribution mark = new OrderAttribution(order.getId(), touch.linkId(), touch.id(), touch.clickedAt(),
                order.getCreatedAt(), null);
        store.insert(mark);
        return mark;
    }
}
