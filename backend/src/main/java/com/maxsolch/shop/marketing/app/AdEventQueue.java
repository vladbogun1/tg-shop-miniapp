package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.marketing.domain.AdEvent;
import com.maxsolch.shop.marketing.domain.AdEvent.Item;
import com.maxsolch.shop.marketing.domain.AdEvent.Payload;
import com.maxsolch.shop.marketing.domain.AdEvent.Type;
import com.maxsolch.shop.marketing.domain.AdTouch;
import com.maxsolch.shop.marketing.infra.MarketingOutboxStore;
import com.maxsolch.shop.marketing.infra.MarketingProperties;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Puts events for TikTok into the outbox, and only when all of it holds: the sending is on, the visit came by a TikTok
 * click and the visitor has not refused. Otherwise nothing is even stored.
 */
@Component
class AdEventQueue {

    /** More products than a person looks at in one visit: beyond it is a script. */
    private static final int MAX_PER_VISIT = 60;

    private final MarketingOutboxStore outbox;
    private final MarketingProperties props;
    private final Products products;
    private final Clock clock;

    AdEventQueue(MarketingOutboxStore outbox, MarketingProperties props, Products products, Clock clock) {
        this.outbox = outbox;
        this.props = props;
        this.products = products;
        this.clock = clock;
    }

    boolean active() {
        return props.getMarketing().getTiktok().active();
    }

    boolean allowed(AdTouch touch) {
        return active() && touch.sendable();
    }

    void checkout(AdTouch touch) {
        if (allowed(touch)) {
            Instant now = clock.instant();
            outbox.add("checkout:" + UuidUtil.toString(touch.id()), Type.CHECKOUT, touch.id(),
                    new Payload("/checkout", null, List.of()), now, now);
        }
    }

    /** {@code what}: VIEW or CART, once per product and visit; the price is the shop's, not the browser's. */
    void product(AdTouch touch, String what, byte[] productId) {
        Type type = "VIEW".equals(what) ? Type.VIEW : "CART".equals(what) ? Type.CART : null;
        if (type == null || !allowed(touch) || outbox.countOf(touch.id()) >= MAX_PER_VISIT) {
            return;
        }
        products.findById(productId).ifPresent(p -> {
            Instant now = clock.instant();
            String id = UuidUtil.toString(productId);
            outbox.add(type.name().toLowerCase() + ":" + UuidUtil.toString(touch.id()) + ":" + id, type, touch.id(),
                    new Payload("/product/" + p.getSlug(), p.getPriceMinor(), List.of(new Item(id, 1, p.getPriceMinor()))),
                    now, now);
        });
    }

    void purchase(AdTouch touch, String orderId, long totalMinor, List<Item> items, Instant paidAt) {
        if (allowed(touch)) {
            outbox.add("purchase:" + orderId, Type.PURCHASE, touch.id(), new Payload("/checkout", totalMinor, items),
                    paidAt, clock.instant());
        }
    }
}
