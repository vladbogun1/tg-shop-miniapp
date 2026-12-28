package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.ShipmentStage;
import com.maxsolch.shop.delivery.infra.OrderShipmentRepository;
import com.maxsolch.shop.delivery.infra.ParcelLinkRepository;
import com.maxsolch.shop.order.app.OrderSellers;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/** What still depends on a cabinet's key: while anything does, the key stays. */
@Component
class NpAccountUse {

    /** Older ones are not followed any more, whatever stage they stopped at. */
    private static final Duration FOLLOWED = Duration.ofDays(90);

    private final OrderShipmentRepository shipments;
    private final ParcelLinkRepository links;
    private final SaveAttempts attempts;
    private final OrderSellers orders;
    private final Clock clock;

    NpAccountUse(OrderShipmentRepository shipments, ParcelLinkRepository links, SaveAttempts attempts, OrderSellers orders,
                 Clock clock) {
        this.orders = orders;
        this.shipments = shipments;
        this.links = links;
        this.attempts = attempts;
        this.clock = clock;
    }

    /** Parcels that still need the key: on their way, or picked up so lately that the buyer may send them back. */
    long inWork(NpAccount a) {
        return served(a, clock.instant().minus(ShipmentTrackingService.WATCH_RECEIVED));
    }

    /** Of those, not picked up yet. */
    long moving(NpAccount a) {
        return served(a, clock.instant());
    }

    private long served(NpAccount a, Instant receivedSince) {
        boolean first = NpAccount.isFirst(a.getId());
        List<String> done = List.of(ShipmentStage.RECEIVED.name(), ShipmentStage.CANCELLED.name());
        return shipments.countServedBy(a.getId(), first, done, receivedSince, clock.instant().minus(FOLLOWED))
                + links.countServedBy(a.getId(), first, done, clock.instant().minus(LinkedParcelPolling.FOLLOW));
    }

    boolean madeAny(NpAccount a) {
        return shipments.anyMadeBy(a.getId(), NpAccount.isFirst(a.getId()));
    }

    /** Orders placed on this seller. */
    boolean soldAny(NpAccount a) {
        return orders.hasAny(a.getId());
    }

    /** Before another cabinet becomes the main one: orders without a seller go on counting as this one's. */
    void keepOrders() {
        orders.assignSellerless();
    }

    /** Its orders still to be sent would have nobody to send them. */
    void requireNoOrders(NpAccount a) {
        int left = orders.toShip(a.getId());
        if (left > 0) {
            throw NpErrors.bad("За «" + a.getName() + "» ещё заказов без ТТН: " + left
                    + " — сначала передайте их другому ФОПу («Настройки» → «ФОПы»)");
        }
    }

    /** It never made a waybill, none may be hiding there, and no order was placed on it. */
    boolean unused(NpAccount a) {
        return !madeAny(a) && !soldAny(a) && attempts.ordersIn(a.getId()).isEmpty();
    }

    void forgetExpired() {
        attempts.forgetExpired();
    }

    void requireIdle(NpAccount a) {
        long parcels = inWork(a);
        if (parcels > 0) {
            throw NpErrors.bad("Ключ кабинета «" + a.getName() + "» ещё нужен: посылок в работе — " + moving(a)
                    + ", получены меньше месяца назад (покупатель может вернуть) — " + (parcels - moving(a)));
        }
        List<byte[]> unfinished = attempts.ordersIn(a.getId());
        if (!unfinished.isEmpty()) {
            throw NpErrors.bad("Новая почта не ответила на создание ТТН в кабинете «" + a.getName() + "»: "
                    + unfinished.stream().map(id -> "#" + UuidUtil.toString(id).substring(0, 8))
                    .collect(Collectors.joining(", "))
                    + " — откройте заказ и нажмите «Упаковано» ещё раз, чтобы найти её");
        }
    }
}
