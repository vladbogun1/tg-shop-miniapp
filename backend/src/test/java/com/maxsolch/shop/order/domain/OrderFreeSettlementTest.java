package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** An order a discount made free counts as paid; what happens to that mark when it stops being free. */
class OrderFreeSettlementTest {

    private static final Instant CREATED = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant FREED = Instant.parse("2026-12-20T11:00:00Z");
    private static final Instant ADDED = Instant.parse("2026-12-24T10:00:00Z");

    private static Order cashPickup() {
        Order o = new Order();
        OrderFixtures.set(o, "id", UuidUtil.randomBytes());
        OrderStates.withStatus(o, OrderStatus.NEW);
        OrderFixtures.set(o, "deliveryMethod", DeliveryMethod.PICKUP);
        OrderFixtures.set(o, "items", new ArrayList<>());
        OrderFixtures.set(o, "createdAt", CREATED);
        o.choosePaymentOnDelivery(new byte[16], "Готівкою при отриманні");
        return o;
    }

    private static void add(Order o, long priceMinor, Instant now) {
        OrderItem line = new OrderItem();
        OrderFixtures.set(line, "priceMinorSnapshot", priceMinor);
        OrderFixtures.set(line, "quantity", 1);
        o.addLine(line);
        o.settleIfFree(now);
    }

    private static void discount(Order o, long amountMinor, Instant now) {
        o.applyDiscount(amountMinor);
        o.settleIfFree(now);
    }

    @Test
    void orderPaidWithMoney_staysPaid_whenGoodsAreAdded() {
        Order o = cashPickup();
        add(o, 10_000, CREATED);
        o.recordReceived(10_000, FREED);

        add(o, 5_000, ADDED);

        assertThat(o.isPaid()).isTrue();
        assertThat(o.getPaidAt()).isEqualTo(FREED);
    }

    @Test
    void orderPaidWithMoney_staysPaid_afterADiscountToZeroAndBack() {
        Order o = cashPickup();
        add(o, 10_000, CREATED);
        o.recordReceived(10_000, FREED);

        discount(o, 10_000, ADDED);
        discount(o, 0, ADDED);

        assertThat(o.isPaid()).isTrue();
        assertThat(o.getPaidAt()).isEqualTo(FREED);
    }

    @Test
    void freeCashOrder_isUnpaidAgain_whenPaidGoodsAreAdded_andTheHoldStartsThen() {
        Order o = cashPickup();
        add(o, 10_000, CREATED);
        discount(o, 10_000, FREED);
        assertThat(o.isPaid()).isTrue();

        add(o, 5_000, ADDED);

        assertThat(o.isPaid()).isFalse();
        assertThat(o.getPaidAt()).isNull();
        assertThat(o.holdStartedAt()).isEqualTo(ADDED);
        // По этим двум признакам его считает лимит «одного открытого заказа при получении».
        assertThat(o.isPaymentOnDelivery()).isTrue();
    }

    @Test
    void freeCashOrder_isUnpaidAgain_whenTheDiscountIsRemoved() {
        Order o = cashPickup();
        add(o, 10_000, CREATED);
        discount(o, 10_000, FREED);

        discount(o, 0, ADDED);

        assertThat(o.isPaid()).isFalse();
        assertThat(o.holdStartedAt()).isEqualTo(ADDED);
    }

    @Test
    void laterEditsOfTheUnpaidOrder_doNotRestartTheHold() {
        Order o = cashPickup();
        add(o, 10_000, CREATED);
        discount(o, 10_000, FREED);
        add(o, 5_000, ADDED);

        add(o, 5_000, ADDED.plusSeconds(3600));

        assertThat(o.holdStartedAt()).isEqualTo(ADDED);
    }

    @Test
    void orderThatWasNeverFree_countsTheHoldFromItsCreation() {
        Order o = cashPickup();
        add(o, 10_000, ADDED);

        assertThat(o.holdStartedAt()).isEqualTo(CREATED);
    }

    @Test
    void freeOnlineOrder_keepsItsMarkWhenGoodsAreAdded() {
        Order o = cashPickup();
        o.choosePayment(new byte[16], "Онлайн", 0, CREATED.plusSeconds(86_400));
        OrderFixtures.set(o, "paymentOnDelivery", false);
        add(o, 10_000, CREATED);
        discount(o, 10_000, FREED);

        add(o, 5_000, ADDED);

        // Отдельный, не чинённый случай (docs/TODO.md): срок оплаты у такого заказа уже стёрт.
        assertThat(o.isPaid()).isTrue();
    }
}
