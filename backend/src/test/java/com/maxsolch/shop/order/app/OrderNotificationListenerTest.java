package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderEvents;

import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.infra.OrderRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import java.util.concurrent.Executor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Which events keep the seller's «К ОТПРАВКЕ» card in step with the order's status. */
class OrderNotificationListenerTest {

    private static final byte[] ID = new byte[16];

    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderSellerNotifier notifications = mock(OrderSellerNotifier.class);
    private final OrderCustomerNotifier customer = mock(OrderCustomerNotifier.class);
    private final OrderNotificationListener listener =
            new OrderNotificationListener(orders, mock(EntityManager.class), notifications,
                    customer, mock(PlatformTransactionManager.class), (Executor) Runnable::run);

    private Order order(OrderStatus status) {
        Order o = new Order();
        OrderFixtures.set(o, "id", ID);
        OrderStates.withStatus(o, status);
        when(orders.findWithItemsById(ID)).thenReturn(Optional.of(o));
        return o;
    }

    @Test
    void statusChangedToApprovedSyncsTheDispatchCard() {
        Order o = order(OrderStatus.APPROVED);
        listener.onStatusChanged(new OrderEvents.StatusChanged(ID));
        verify(notifications).syncDispatchCard(o);
        verify(notifications, never()).removeDispatchCard(any(Order.class));
    }

    @Test
    void statusChangedToAnythingElseRemovesTheDispatchCard() {
        for (OrderStatus s : new OrderStatus[]{OrderStatus.NEW, OrderStatus.SHIPPED, OrderStatus.DELIVERED, OrderStatus.REJECTED}) {
            Order o = order(s);
            listener.onStatusChanged(new OrderEvents.StatusChanged(ID));
            verify(notifications).removeDispatchCard(o);
            verify(notifications, never()).syncDispatchCard(o);
        }
    }

    @Test
    void exchangeFollowsTheSameRule() {
        Order approved = order(OrderStatus.APPROVED);
        listener.onExchanged(new OrderEvents.Exchanged(ID, false, null));
        verify(notifications).syncDispatchCard(approved);

        Order shipped = order(OrderStatus.SHIPPED);
        listener.onExchanged(new OrderEvents.Exchanged(ID, false, null));
        verify(notifications).removeDispatchCard(shipped);
    }

    @Test
    void aReturnOnlyRefreshesAnApprovedCardAndNeverRemoves() {
        Order approved = order(OrderStatus.APPROVED);
        listener.onReturned(new OrderEvents.Returned(ID, false, null, 0));
        verify(notifications).syncDispatchCard(approved);

        Order shipped = order(OrderStatus.SHIPPED);
        listener.onReturned(new OrderEvents.Returned(ID, false, null, 0));
        verify(notifications, never()).syncDispatchCard(shipped);
        verify(notifications, never()).removeDispatchCard(any(Order.class));
    }

    @Test
    void aGuestIsToldInTheTransactionAndNotAgainAfterIt() {
        Order guest = order(OrderStatus.APPROVED);
        guest.placeAsGuest("uk");
        OrderEvents.StatusChanged event = new OrderEvents.StatusChanged(ID);

        listener.onStatusChanged(event);
        verify(customer, never()).notifyCustomerStatus(any());
        verify(notifications).syncDispatchCard(guest);

        GuestMail mail = mock(GuestMail.class);
        GuestLetterListener letters = new GuestLetterListener(mail, orders, new CustomerNews(customer), mock(GuestHeldLetters.class));
        letters.on(event); // not a guest's order, or no mailbox
        verify(customer, never()).notifyCustomerStatus(any());
        when(mail.canReach(ID)).thenReturn(true);
        letters.on(event);
        verify(customer).notifyCustomerStatus(guest);
    }

    @Test
    void aLetterThatCannotBeWrittenDoesNotUndoTheChange() {
        Order guest = order(OrderStatus.APPROVED);
        GuestMail mail = mock(GuestMail.class);
        when(mail.canReach(ID)).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("text")).when(customer).notifyCustomerStatus(guest);

        new GuestLetterListener(mail, orders, new CustomerNews(customer), mock(GuestHeldLetters.class)).on(new OrderEvents.StatusChanged(ID));

        verify(customer).notifyCustomerStatus(guest);
    }
}
