package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.marketing.domain.AdEvent;
import com.maxsolch.shop.marketing.domain.OrderAttribution;
import com.maxsolch.shop.marketing.infra.AdTouchStore;
import com.maxsolch.shop.order.app.MoneyLedger;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderMoneyMovement.Channel;
import com.maxsolch.shop.order.domain.OrderMoneyMovement.Kind;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The purchase TikTok learns from: the FIRST real money of an order, a 100 ₴ prepayment included, with the full total of
 * the order as its value. Read from the money journal, so the way of paying does not matter.
 */
@Component
class AdPurchases {

    /** Money moved between orders, or paid by the carrier, is not a customer buying. */
    private static final Set<String> NOT_A_CUSTOMER =
            Set.of(Channel.MERGE.name(), Channel.EXCHANGE.name(), Channel.NP_CLAIM.name());

    private final MoneyLedger ledger;
    private final AdTouchStore touches;
    private final AdEventQueue events;

    AdPurchases(MoneyLedger ledger, AdTouchStore touches, AdEventQueue events) {
        this.ledger = ledger;
        this.touches = touches;
        this.events = events;
    }

    void queue(Order order, OrderAttribution mark) {
        if (!events.active() || order.getTotalMinor() <= 0) {
            return;
        }
        firstPayment(ledger.of(order.getId())).ifPresent(at -> touches.byId(mark.touchId()).ifPresent(touch ->
                events.purchase(touch, UuidUtil.toString(order.getId()), order.getTotalMinor(), items(order), at)));
    }

    /** Empty also when money came from a merged order: that order has already been reported as a purchase. */
    static Optional<Instant> firstPayment(List<OrderMoneyMovement> journal) {
        List<OrderMoneyMovement> in = journal.stream()
                .filter(m -> Kind.PAYMENT.name().equals(m.getKind()) && m.getAmountMinor() > 0).toList();
        if (in.stream().anyMatch(m -> Channel.MERGE.name().equals(m.getChannel()))) {
            return Optional.empty();
        }
        return in.stream().filter(m -> !NOT_A_CUSTOMER.contains(m.getChannel()))
                .map(OrderMoneyMovement::getOccurredAt).min(Instant::compareTo);
    }

    private static List<AdEvent.Item> items(Order order) {
        return order.getItems().stream().filter(i -> !i.isGift())
                .map(i -> new AdEvent.Item(UuidUtil.toString(i.getProductId()), i.getQuantity(), i.getPriceMinorSnapshot()))
                .toList();
    }
}
