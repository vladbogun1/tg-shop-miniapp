package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The admin's order buttons: the scenario runs, then exactly one audit entry says what was done. */
class AdminOrdersTest {

    private final AdminOrderQueries queries = mock(AdminOrderQueries.class);
    private final OrderLookup lookup = mock(OrderLookup.class);
    private final OrderEditing editing = mock(OrderEditing.class);
    private final OrderPayments orderPayments = mock(OrderPayments.class);
    private final OrderArchive archive = mock(OrderArchive.class);
    private final OrderMerge merges = mock(OrderMerge.class);
    private final OrderOnlinePayments payments = mock(OrderOnlinePayments.class);
    private final OrderDispatchNotifier dispatch = mock(OrderDispatchNotifier.class);
    private final MessageService messages = mock(MessageService.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final CurrentActor actor = mock(CurrentActor.class);

    private final Order order = new Order();
    private final String id;
    private AdminOrders orders;

    AdminOrdersTest() {
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        id = UuidUtil.toString(order.getId());
    }

    @BeforeEach
    void setUp() {
        when(queries.load(id)).thenReturn(order);
        org.mockito.Mockito.lenient().when(payments.changingSum(any(), any()))
                .thenAnswer(inv -> inv.<java.util.function.Supplier<?>>getArgument(1).get());
        when(audit.currentAdminName()).thenReturn("Иван");
        orders = new AdminOrders(queries, lookup, mock(Checkout.class), editing, orderPayments, archive,
                mock(OrderGiftCases.class), mock(OrderDeliveryEditing.class), merges, payments, dispatch, messages,
                audit, actor);
    }

    @Test
    void broadcastDispatch_auditsHowManyCardsWerePosted() {
        when(dispatch.broadcastDispatch()).thenReturn(3);

        assertThat(orders.broadcastDispatch()).isEqualTo(3);

        verify(audit).record("DISPATCH_BROADCAST", "ORDER", null, "карточек к отправке выложено заново: 3");
    }

    @Test
    void discount_isChangedOnlyWhileTheOldSumCannotBePaid() {
        when(editing.applyDiscount(any(), any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(order);

        orders.applyDiscount(id, null, 10_000L, null, true, true);

        org.mockito.InOrder in = org.mockito.Mockito.inOrder(editing, payments);
        in.verify(payments).changingSum(any(), any());
        in.verify(editing).applyDiscount(any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void merge_runsWhileNeitherOldSumCanBePaid_inTheSameOrderEitherWay() {
        Order low = orderWithId(1);
        Order high = orderWithId(200); // above 127: the ids are compared unsigned
        when(merges.merge(any(), any(), anyBoolean(), anyBoolean(), any(), any()))
                .thenAnswer(inv -> new OrderMerge.Result(low, high, "ok"));

        for (Order target : new Order[]{low, high}) {
            org.mockito.Mockito.clearInvocations(payments, merges);
            Order source = target == low ? high : low;
            orders.merge(UuidUtil.toString(target.getId()), UuidUtil.toString(source.getId()), false, false, null);

            org.mockito.InOrder in = org.mockito.Mockito.inOrder(payments, merges);
            in.verify(payments).changingSum(eq(low.getId()), any());
            in.verify(payments).changingSum(eq(high.getId()), any());
            in.verify(merges).merge(eq(target.getId()), eq(source.getId()), anyBoolean(), anyBoolean(), any(), any());
        }
    }

    @Test
    void merge_theBankDidNotCloseAPage_nothingIsMerged() {
        Order low = orderWithId(1);
        Order high = orderWithId(2);
        org.mockito.Mockito.doThrow(new DomainException.Conflict(OrderError.PAYMENT_IN_PROGRESS))
                .when(payments).changingSum(eq(high.getId()), any());

        assertThatThrownBy(() -> orders.merge(UuidUtil.toString(low.getId()), UuidUtil.toString(high.getId()), false,
                false, null)).isInstanceOf(DomainException.Conflict.class);

        verifyNoInteractions(merges);
        verify(audit, never()).record(any(), any(), any(), any());
    }

    private Order orderWithId(int lastByte) {
        Order o = new Order();
        byte[] key = new byte[16];
        key[0] = (byte) lastByte;
        OrderFixtures.set(o, "id", key);
        when(queries.load(UuidUtil.toString(key))).thenReturn(o);
        return o;
    }

    @Test
    void discount_clear_auditsRemoval() {
        when(editing.applyDiscount(any(), any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(order);

        orders.applyDiscount(id, null, null, null, true, true);

        verify(audit).record("ORDER_DISCOUNT", "ORDER", id, "скидка снята");
    }

    @Test
    void discount_byPromoCode_namesTheCode() {
        when(editing.applyDiscount(any(), any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(order);

        orders.applyDiscount(id, "SALE", null, null, false, true);

        verify(audit).record("ORDER_DISCOUNT", "ORDER", id, "скидка: промокод SALE");
    }

    @Test
    void setPaid_blankChannelMeansOther_andNoteIsAudited() {
        when(orderPayments.markPaid(any(), anyLong(), any(), any(), any())).thenReturn(order);

        orders.setPaid(id, 0, " ", " нал ");

        verify(orderPayments).markPaid(eq(order.getId()), eq(0L), eq(OrderMoneyMovement.Channel.OTHER), eq("Иван"),
                eq(" нал "));
        verify(audit).record(eq("ORDER_PAID"), eq("ORDER"), eq(id), org.mockito.ArgumentMatchers.contains("оплата снята"));
    }

    @Test
    void sendMessage_isSignedWithTheActingAdmin() {
        when(actor.userId()).thenReturn(42L);
        SendMessageRequest req = new SendMessageRequest("привет", "TEXT", null, null, null, null);

        orders.sendMessage(id, req);

        verify(messages).postAdminMessage(order.getId(), 42L, "Иван", req);
    }

    @Test
    void archive_failure_leavesNoAuditEntry() {
        when(archive.archive(any(), any(), any())).thenThrow(new DomainException.BadRequest(OrderError.CANNOT_CANCEL) {
            @Override
            public String getMessage() {
                return "нельзя";
            }
        });

        assertThatThrownBy(() -> orders.archive(id, "x")).isInstanceOf(DomainException.BadRequest.class);

        verify(audit, never()).record(any(), any(), any(), any());
        verify(archive, never()).unarchive(isNull());
    }

    private static long anyLong() {
        return org.mockito.ArgumentMatchers.anyLong();
    }
}
