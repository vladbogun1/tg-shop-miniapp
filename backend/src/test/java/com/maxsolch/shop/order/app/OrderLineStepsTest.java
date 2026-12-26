package com.maxsolch.shop.order.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderLineStepsTest {

    private final OrderOps ops = mock(OrderOps.class);
    private final OrderGifts gifts = mock(OrderGifts.class);
    private final OrderOnlinePayments payments = mock(OrderOnlinePayments.class);
    private final OrderLineSteps lines = new OrderLineSteps(ops, mock(Products.class), mock(OrderStock.class),
            mock(Stock.class), gifts, mock(ParcelGuard.class), payments);
    private final Order order = new Order();

    @Test
    void theGoodsDoNotChangeWhileTheBankTakesMoneyForTheOldSum() {
        byte[] id = new byte[16];
        when(ops.lock(id)).thenReturn(order);
        when(payments.hasPaymentInFlight(id)).thenReturn(true);

        assertThatThrownBy(() -> lines.lockEditable(id)).isInstanceOfSatisfying(DomainException.BadRequest.class,
                e -> assertThat(e.getCode()).isEqualTo(OrderError.PAYMENT_IN_PROGRESS.code()));
    }

    @Test
    void aPrizeBroughtByAMergeLeaves_theOrdersOwnCaseStays() {
        OrderItem own = prize("Own");
        OrderItem brought = prize("Brought");
        OrderFixtures.set(order, "giftCaseStatus", GiftCaseRules.GIFT_CASE_OPENED);

        when(gifts.casePrizeIs(any(), any())).thenReturn(true);

        lines.take(order, brought);
        assertThat(order.getGiftCaseStatus()).isEqualTo(GiftCaseRules.GIFT_CASE_OPENED);
        verify(gifts, never()).deleteCase(any());

        lines.take(order, own);
        assertThat(order.getGiftCaseStatus()).isNull();
        verify(gifts).deleteCase(any());
    }

    @Test
    void theOwnCaseGaveADiscount_aBroughtPrizeIsNotItsPrize() {
        OrderItem brought = prize("Brought");
        OrderFixtures.set(order, "giftCaseStatus", GiftCaseRules.GIFT_CASE_OPENED);
        when(gifts.casePrizeIs(any(), any())).thenReturn(false);

        lines.take(order, brought);

        assertThat(order.getGiftCaseStatus()).isEqualTo(GiftCaseRules.GIFT_CASE_OPENED);
        verify(gifts, never()).deleteCase(any());
    }

    private OrderItem prize(String title) {
        OrderItem i = OrderItem.autoGift(order, new byte[16], title, 100, "RARE");
        order.addLine(i);
        return i;
    }
}
