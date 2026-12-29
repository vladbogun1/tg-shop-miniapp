package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.order.domain.OrderMoney;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.domain.PaymentPostponement;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.seller.OneSeller;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderMergeTest {

    private OrderRepository orders;
    private OrderOps ops;
    private MoneyLedger ledger;
    private OrderMerge service;
    private OrderOnlinePayments payments;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        ops = mock(OrderOps.class);
        when(ops.now()).thenAnswer(inv -> Instant.now());
        when(ops.saveNow(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        ledger = mock(MoneyLedger.class);
        payments = mock(OrderOnlinePayments.class);
        service = new OrderMerge(orders, ops, mock(DomainEvents.class), ledger, payments,
                new CashPickupGuard(OrderApp.defaultSettings()), mock(OrderItemJournal.class), OneSeller.sellers());
        when(orders.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        // The real recompute: subtotal from the lines, the absolute discount capped at it.
        doAnswer(inv -> {
            Order o = inv.getArgument(0);
            long sub = o.getItems().stream().mapToLong(i -> i.getPriceMinorSnapshot() * i.getQuantity()).sum();
            OrderFixtures.set(o, "subtotalMinor", sub);
            OrderFixtures.set(o, "discountMinor", Math.min(o.getDiscountMinor(), sub));
            OrderFixtures.set(o, "totalMinor", sub - o.getDiscountMinor());
            return null;
        }).when(ops).settleIfFree(any());
    }

    private Order order(OrderStatus status, long tgUserId, OrderItem... items) {
        Order o = new Order();
        OrderFixtures.set(o, "id", UuidUtil.toBytes(UUID.randomUUID().toString()));
        OrderStates.withStatus(o, status);
        OrderFixtures.set(o, "tgUserId", tgUserId);
        OrderFixtures.set(o, "phone", "+380671234567");
        OrderFixtures.set(o, "createdAt", Instant.now());
        long sub = 0;
        for (OrderItem i : items) {
            OrderFixtures.set(i, "order", o);
            o.addLine(i);
            sub += i.getPriceMinorSnapshot() * i.getQuantity();
        }
        OrderFixtures.set(o, "subtotalMinor", sub);
        OrderFixtures.set(o, "totalMinor", sub);
        when(ops.lock(argThat(o.getId()))).thenReturn(o);
        return o;
    }

    private static byte[] argThat(byte[] id) {
        return org.mockito.ArgumentMatchers.argThat(a -> Arrays.equals(a, id));
    }

    private static OrderItem item(String title, long price, int qty) {
        OrderItem i = new OrderItem();
        OrderFixtures.set(i, "productId", UuidUtil.toBytes(UUID.randomUUID().toString()));
        OrderFixtures.set(i, "titleSnapshot", title);
        OrderFixtures.set(i, "priceMinorSnapshot", price);
        OrderFixtures.set(i, "quantity", qty);
        return i;
    }

    @Test
    void merge_withAPaymentInFlightOnEitherOrder_isRefusedUnderTheLockAndChangesNothing() {
        Order a = order(OrderStatus.APPROVED, 42, item("A", 10_000, 1));
        Order b = order(OrderStatus.APPROVED, 42, item("B", 5_000, 1));
        when(payments.hasPaymentInFlight(argThat(b.getId()))).thenReturn(true);

        assertThatThrownBy(() -> service.merge(a.getId(), b.getId(), false, false, null, "admin"))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.getCode()).isEqualTo(OrderError.ONE_ORDER_PAYMENT_PENDING.code()));
        assertThat(a.getItems()).hasSize(1);
        assertThat(b.getStatus()).isEqualTo(OrderStatus.APPROVED);
        verify(ops, org.mockito.Mockito.atLeastOnce()).lock(any());
    }

    private Order cashPickup(long price) {
        Order o = order(OrderStatus.APPROVED, 42, item("Коврик", price, 1));
        OrderFixtures.set(o, "deliveryMethod", DeliveryMethod.PICKUP);
        OrderFixtures.set(o, "paymentOnDelivery", true);
        return o;
    }

    /** Наложка на НП выключена: неоплаченный наличный самовывоз не уезжает посылкой через адрес второго заказа. */
    @Test
    void merge_unpaidCashPickup_doesNotTakeTheParcelAddress_unlessMoneyComesWithIt() {
        Order pickup = cashPickup(100_000);
        Order parcel = order(OrderStatus.APPROVED, 42, item("Глайды", 15_000, 1));
        OrderFixtures.set(parcel, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);

        assertThatThrownBy(() -> service.merge(pickup.getId(), parcel.getId(), true, false, null, "admin"))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.getCode()).isEqualTo(OrderError.CASH_PICKUP_TO_NP_UNPAID.code()));
        assertThat(pickup.getItems()).hasSize(1);
        assertThat(parcel.getStatus()).isEqualTo(OrderStatus.APPROVED);

        // its own address kept: the parcel's goods are simply picked up too, paid in cash
        assertThat(service.merge(pickup.getId(), parcel.getId(), false, false, null, "admin").target().getItems())
                .hasSize(2);

        Order second = cashPickup(100_000);
        Order prepaid = order(OrderStatus.APPROVED, 42, item("Мышь", 280_000, 1));
        OrderFixtures.set(prepaid, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(prepaid, "receivedMinor", 10_000);
        OrderFixtures.set(prepaid, "paid", true);
        assertThat(service.merge(second.getId(), prepaid.getId(), true, false, null, "admin").target()
                .getDeliveryMethod()).isEqualTo(DeliveryMethod.NOVA_POSHTA);
    }

    /** То же в обратную сторону: остаётся посылка, а наличный самовывоз вливается в неё со своим товаром. */
    @Test
    void merge_unpaidCashPickup_doesNotJoinAParcelNobodyPaidFor() {
        Order parcel = order(OrderStatus.APPROVED, 42, item("Глайды", 15_000, 1));
        OrderFixtures.set(parcel, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(parcel, "discountMinor", 15_000);
        OrderFixtures.set(parcel, "totalMinor", 0);
        OrderFixtures.set(parcel, "paid", true);
        Order pickup = cashPickup(100_000);

        assertThatThrownBy(() -> service.merge(parcel.getId(), pickup.getId(), false, false, null, "admin"))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.getCode()).isEqualTo(OrderError.CASH_PICKUP_TO_NP_UNPAID.code()));
        assertThat(parcel.getItems()).hasSize(1);
        assertThat(pickup.getStatus()).isEqualTo(OrderStatus.APPROVED);

        // both picked up at the shop: nothing goes by post
        assertThat(service.merge(parcel.getId(), pickup.getId(), true, false, null, "admin").target()
                .getDeliveryMethod()).isEqualTo(DeliveryMethod.PICKUP);

        // the parcel has a prepayment: the pickup's goods join its rest, as with any order
        Order prepaid = order(OrderStatus.APPROVED, 42, item("Мышь", 280_000, 1));
        OrderFixtures.set(prepaid, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(prepaid, "receivedMinor", 10_000);
        OrderFixtures.set(prepaid, "paid", true);
        Order second = cashPickup(100_000);
        assertThat(service.merge(prepaid.getId(), second.getId(), false, false, null, "admin").target().getItems())
                .hasSize(2);
    }

    /** The real case of 25.10: a mouse with 100 ₴ prepaid + glides fully covered by a case prize code. */
    @Test
    void merge_freeOrderIntoPrepaidOne_oneParcelWithTheRestOnDelivery() {
        Order mouse = order(OrderStatus.APPROVED, 42, item("Мышь", 280_000, 1));
        OrderFixtures.set(mouse, "prepaymentMinor", 10_000);
        OrderFixtures.set(mouse, "receivedMinor", 10_000);
        OrderFixtures.set(mouse, "paid", true);
        OrderFixtures.set(mouse, "paymentDueAt", Instant.now());
        Order glides = order(OrderStatus.APPROVED, 42, item("Глайды", 15_000, 1));
        OrderFixtures.set(glides, "discountMinor", 15_000);
        OrderFixtures.set(glides, "totalMinor", 0);
        OrderFixtures.set(glides, "promoCode", "CASE9TSRK7");
        OrderFixtures.set(glides, "paid", true);

        OrderMerge.Result r = service.merge(mouse.getId(), glides.getId(), false, true, null, "admin");

        Order t = r.target();
        assertThat(t.getItems()).hasSize(2);
        assertThat(t.getSubtotalMinor()).isEqualTo(295_000);
        assertThat(t.getDiscountMinor()).isEqualTo(15_000);
        assertThat(t.getTotalMinor()).isEqualTo(280_000);
        assertThat(t.getPromoCode()).isEqualTo("CASE9TSRK7");
        assertThat(t.getReceivedMinor()).isEqualTo(10_000);
        assertThat(OrderMoney.amountDueMinor(t)).isZero();
        assertThat(OrderMoney.codMinor(t)).isEqualTo(270_000);

        Order s = r.source();
        assertThat(s.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(s.getRejectReasonCode()).isEqualTo("MERGED");
        assertThat(s.getMergedIntoOrderId()).isEqualTo(mouse.getId());
        assertThat(s.getItems()).hasSize(1); // its own lines stay for the history
    }

    @Test
    void merge_movesTheReceivedMoneyThroughTheJournal_andSameLinesAddUp() {
        OrderItem pad = item("Коврик", 80_000, 1);
        Order first = order(OrderStatus.NEW, 7, pad);
        OrderFixtures.set(first, "paymentDueAt", Instant.now().plusSeconds(3600));
        OrderItem pad2 = item("Коврик", 80_000, 1);
        OrderFixtures.set(pad2, "productId", pad.getProductId());
        Order second = order(OrderStatus.NEW, 7, pad2);
        OrderFixtures.set(second, "receivedMinor", 80_000);
        OrderFixtures.set(second, "paid", true);

        OrderMerge.Result r = service.merge(first.getId(), second.getId(), false, false, null, "admin");

        assertThat(r.target().getItems()).hasSize(1);
        assertThat(r.target().getItems().get(0).getQuantity()).isEqualTo(2);
        assertThat(r.target().getReceivedMinor()).isEqualTo(80_000);
        assertThat(r.target().isPaid()).isTrue();
        // Paid half of the full-online order: the rest is a top-up, no auto-cancel.
        assertThat(OrderMoney.amountDueMinor(r.target())).isEqualTo(80_000);
        assertThat(r.source().getRefundedMinor()).isEqualTo(80_000);
        verify(ledger).record(eq(second.getId()), eq(OrderMoneyMovement.Kind.REFUND), eq(OrderMoneyMovement.Channel.MERGE),
                eq(80_000L), any(), eq("admin"), anyString(), isNull());
        verify(ledger).record(eq(first.getId()), eq(OrderMoneyMovement.Kind.PAYMENT), eq(OrderMoneyMovement.Channel.MERGE),
                eq(80_000L), any(), eq("admin"), anyString(), isNull());
    }

    @Test
    void merge_otherCustomer_shippedOrder_orSealedCaseAway_areRefused() {
        Order a = order(OrderStatus.NEW, 1, item("A", 1_000, 1));
        Order b = order(OrderStatus.NEW, 2, item("B", 1_000, 1));
        OrderFixtures.set(b, "phone", "+380509999999");
        assertThatThrownBy(() -> service.merge(a.getId(), b.getId(), false, false, null, "admin"))
                .isInstanceOf(DomainException.BadRequest.class).hasMessageContaining("одного покупателя");

        Order shipped = order(OrderStatus.SHIPPED, 1, item("C", 1_000, 1));
        assertThatThrownBy(() -> service.merge(a.getId(), shipped.getId(), false, false, null, "admin"))
                .isInstanceOf(DomainException.BadRequest.class).hasMessageContaining("до отправки");

        Order sealed = order(OrderStatus.APPROVED, 1, item("D", 1_000, 1));
        OrderFixtures.set(sealed, "giftCaseStatus", GiftCaseRules.GIFT_CASE_SEALED);
        assertThatThrownBy(() -> service.merge(a.getId(), sealed.getId(), false, false, null, "admin"))
                .isInstanceOf(DomainException.BadRequest.class).hasMessageContaining("кейс");
        // The other way round is fine: the case stays with the order that stays.
        assertThat(service.merge(sealed.getId(), a.getId(), false, false, null, "admin").target().getItems()).hasSize(2);
    }

    @Test
    void merge_anOpenedPrizeIntoAnOrderWithASealedCase_isRefused() {
        Order sealed = order(OrderStatus.APPROVED, 1, item("A", 1_000, 1));
        OrderFixtures.set(sealed, "giftCaseStatus", GiftCaseRules.GIFT_CASE_SEALED);
        Order opened = order(OrderStatus.APPROVED, 1, item("B", 1_000, 1));
        opened.addLine(OrderItem.autoGift(opened, new byte[16], "Prize", 100, "RARE"));
        OrderFixtures.set(opened, "giftCaseStatus", GiftCaseRules.GIFT_CASE_OPENED);

        assertThatThrownBy(() -> service.merge(sealed.getId(), opened.getId(), false, false, null, "admin"))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.getCode()).isEqualTo(OrderError.MERGE_PRIZE_INTO_SEALED.code()));
        assertThat(sealed.getItems()).hasSize(1);
    }

    @Test
    void sameCustomer_byPhoneInAnyFormat() {
        Order a = new Order();
        OrderFixtures.set(a, "phone", "+38 (067) 123-45-67");
        Order b = new Order();
        OrderFixtures.set(b, "phone", "0671234567");
        assertThat(OrderMerge.sameCustomer(a, b)).isTrue();
        OrderFixtures.set(b, "phone", "0671234568");
        assertThat(OrderMerge.sameCustomer(a, b)).isFalse();
    }

    @Test
    void merge_keepsTheLaterPostponedDeadline() {
        Instant now = Instant.now();
        Order target = order(OrderStatus.NEW, 7, item("Мышь", 100_000, 1));
        OrderFixtures.set(target, "paymentDueAt", now.plusSeconds(7_200));
        Order source = order(OrderStatus.NEW, 7, item("Коврик", 50_000, 1));
        OrderFixtures.set(source, "paymentDueAt", now.plusSeconds(60));
        PaymentPostponement.postpone(source, 14, now);
        Instant agreed = source.getPaymentDueAt();

        service.merge(target.getId(), source.getId(), false, false, null, "admin");

        assertThat(target.getPaymentDueAt()).isEqualTo(agreed);
        assertThat(PaymentPostponement.active(target)).isTrue();
        assertThat(PaymentPostponement.active(source)).isFalse();
    }
}
