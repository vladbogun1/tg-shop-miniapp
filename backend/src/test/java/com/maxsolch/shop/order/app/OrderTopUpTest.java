package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The top-up the shop takes on itself must not be payable any more; the other choices leave the page alone. */
class OrderTopUpTest {

    private final AdminOrderQueries queries = mock(AdminOrderQueries.class);
    private final OrderTopUpChange change = mock(OrderTopUpChange.class);
    private final OrderOnlinePayments payments = mock(OrderOnlinePayments.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final OrderTopUp topUp = new OrderTopUp(queries, change, payments, audit);
    private final Order order = new Order();
    private String id;

    @BeforeEach
    void setUp() {
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        id = UuidUtil.toString(order.getId());
        when(queries.load(id)).thenReturn(order);
        when(change.apply(any(), any())).thenReturn(new OrderTopUpChange.Applied(order, "x"));
    }

    @Test
    void waive_closesThePaymentPageFirst() {
        when(payments.changingSum(any(), any())).thenAnswer(inv -> inv.<Supplier<?>>getArgument(1).get());

        assertThat(topUp.choose(id, OrderTopUp.Mode.WAIVE)).isSameAs(order);

        InOrder in = inOrder(payments, change);
        in.verify(payments).changingSum(eq(order.getId()), any());
        in.verify(change).apply(order.getId(), OrderTopUp.Mode.WAIVE);
    }

    @Test
    void waive_thePageIsNotClosed_theTopUpStays() {
        when(payments.changingSum(any(), any())).thenThrow(new DomainException.Conflict(OrderError.PAYMENT_IN_PROGRESS));

        assertThatThrownBy(() -> topUp.choose(id, OrderTopUp.Mode.WAIVE)).isInstanceOf(DomainException.Conflict.class);

        verifyNoInteractions(change, audit);
    }

    @ParameterizedTest
    @EnumSource(value = OrderTopUp.Mode.class, names = {"ONLINE", "ON_DELIVERY"})
    void theCustomerMayGoOnPayingOnline(OrderTopUp.Mode mode) {
        topUp.choose(id, mode);

        verify(change).apply(order.getId(), mode);
        verifyNoInteractions(payments);
    }
}
