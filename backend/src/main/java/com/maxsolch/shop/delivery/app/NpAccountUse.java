package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.ShipmentStage;
import com.maxsolch.shop.delivery.infra.OrderShipmentRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** What still depends on a cabinet's key: while anything does, the key stays. */
@Component
class NpAccountUse {

    /** Older ones are not followed any more, whatever stage they stopped at. */
    private static final Duration FOLLOWED = Duration.ofDays(90);

    private final OrderShipmentRepository shipments;
    private final UnansweredSaves unanswered;
    private final Clock clock;

    NpAccountUse(OrderShipmentRepository shipments, UnansweredSaves unanswered, Clock clock) {
        this.shipments = shipments;
        this.unanswered = unanswered;
        this.clock = clock;
    }

    long inWork(NpAccount a) {
        Instant now = clock.instant();
        return shipments.countServedBy(a.getId(), NpAccount.isFirst(a.getId()),
                List.of(ShipmentStage.RECEIVED.name(), ShipmentStage.CANCELLED.name()),
                now.minus(ShipmentTrackingService.WATCH_RECEIVED), now.minus(FOLLOWED));
    }

    boolean madeAny(NpAccount a) {
        return shipments.anyMadeBy(a.getId(), NpAccount.isFirst(a.getId()));
    }

    void requireIdle(NpAccount a) {
        long parcels = inWork(a);
        if (parcels > 0) {
            throw NpErrors.bad("Ключ кабинета «" + a.getName() + "» ещё нужен: посылок в работе — " + parcels
                    + " (в пути, на почте или получены меньше месяца назад)");
        }
        if (unanswered.anyIn(UuidUtil.toString(a.getId()))) {
            throw NpErrors.bad("Новая почта не ответила на создание ТТН в кабинете «" + a.getName()
                    + "» — сначала нажмите «Упаковано» в том заказе ещё раз, чтобы найти её");
        }
    }
}
