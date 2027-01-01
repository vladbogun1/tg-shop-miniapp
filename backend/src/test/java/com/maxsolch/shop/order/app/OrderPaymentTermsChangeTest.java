package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.domain.PaymentTerms.Choice;
import com.maxsolch.shop.order.domain.PaymentTerms.Mode;
import com.maxsolch.shop.order.infra.OrderProperties;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderPaymentTermsChangeTest {

    private final OrderOps ops = mock(OrderOps.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderPaymentOptions options = mock(OrderPaymentOptions.class);
    private final DomainEvents events = mock(DomainEvents.class);
    private final OrderPaymentTermsChange change = new OrderPaymentTermsChange(ops, orders, options,
            mock(ParcelGuard.class), events, new OrderProperties());
    private final Order order = new Order();

    @BeforeEach
    void prepaidOrder() {
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        OrderFixtures.set(order, "status", OrderStatus.APPROVED);
        OrderFixtures.set(order, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(order, "totalMinor", 260_000L);
        OrderFixtures.set(order, "prepaymentMinor", 10_000L);
        OrderFixtures.set(order, "receivedMinor", 10_000L);
        OrderFixtures.set(order, "paid", true);
        OrderFixtures.set(order, "paymentOptionTitle", "Предоплата 100 грн онлайн");
        when(ops.lock(any())).thenReturn(order);
        when(ops.now()).thenReturn(Instant.parse("2027-01-01T12:00:00Z"));
        when(orders.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(options.findOnline(anyLong())).thenReturn(Optional.empty());
    }

    @Test
    void full_takesTheShopsOption_andPublishesThePaymentEdit() {
        byte[] optionId = UuidUtil.randomBytes();
        when(options.findOnline(0)).thenReturn(Optional.of(
                new OrderPaymentOptions.Option(optionId, "Полная оплата онлайн", false, 0)));

        String audit = change.apply(order.getId(), new Choice(Mode.FULL, 0, true), 10_000).audit();

        assertThat(order.getPaymentOptionId()).isEqualTo(optionId);
        assertThat(order.isBalanceOnDelivery()).isTrue();
        assertThat(audit.replace('\u00a0', ' ')).contains("Предоплата 100 грн онлайн → Полная оплата онлайн")
                .contains("онлайн 2 500 ₴ (по желанию)").endsWith("при получении 0 ₴");
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publish(event.capture());
        assertThat(((OrderEvents.Edited) event.getValue()).kind()).isEqualTo(OrderEvents.EditKind.PAYMENT);
    }

    @Test
    void customSum_getsItsOwnTitle() {
        change.apply(order.getId(), new Choice(Mode.CUSTOM, 90_000, false), 10_000);
        assertThat(order.getPaymentOptionId()).isNull();
        assertThat(order.getPaymentOptionTitle().replace('\u00a0', ' ')).isEqualTo("Предоплата 1 000 ₴ онлайн");
    }

    @Test
    void moneyArrivedSinceTheFormWasOpened_nothingChanges() {
        assertThatThrownBy(() -> change.apply(order.getId(), new Choice(Mode.FULL, 0, false), 0))
                .isInstanceOfSatisfying(DomainException.Conflict.class,
                        e -> assertThat(e.errorCode()).isEqualTo(OrderError.PAYMENT_TERMS_STALE));
        assertThat(order.getPrepaymentMinor()).isEqualTo(10_000);
        verifyNoInteractions(events);
    }
}
