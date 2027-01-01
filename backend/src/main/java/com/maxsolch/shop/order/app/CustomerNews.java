package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.platform.util.Texts;
import org.springframework.stereotype.Component;

/**
 * What the customer is told about an event of their order: one place for the bot ({@link OrderNotificationListener},
 * after the commit) and for a guest's letters ({@link GuestLetterListener}, in the transaction).
 */
@Component
class CustomerNews {

    private final OrderCustomerNotifier customer;

    CustomerNews(OrderCustomerNotifier customer) {
        this.customer = customer;
    }

    void tell(Order order, OrderEvents.ForCustomer event) {
        switch (event) {
            case OrderEvents.Created e -> {
                // The replacement of an exchange is announced by Exchanged (one message, not two).
                if (order.getExchangeOfOrderId() == null) {
                    customer.notifyCustomerStatus(order);
                }
            }
            case OrderEvents.StatusChanged e -> customer.notifyCustomerStatus(order);
            case OrderEvents.Exchanged e -> {
                if (e.notifyCustomer()) {
                    customer.notifyCustomerExchange(order, e.givenSummary());
                }
            }
            case OrderEvents.Returned e -> {
                if (e.notifyCustomer()) {
                    customer.notifyCustomerReturn(order, e.itemsSummary(), e.refundMinor());
                }
            }
            case OrderEvents.GiftCasePromoIssued e -> customer.notifyCustomerCasePromo(
                    order, e.code(), e.percent(), e.amountMinor(), e.expiresAt());
            case OrderEvents.PaymentReceived e -> customer.onPaymentReceived(order, e.amountMinor());
            case OrderEvents.Edited e -> {
                if (e.notifyCustomer()) {
                    edited(order, e).run();
                }
            }
            case OrderEvents.CancelRequestResolved e -> customer.notifyCustomerCancelRequest(order, e.approved());
            case OrderEvents.ChatMessagePosted e -> {
                if (e.fromAdmin()) {
                    // The whole text: the one-line preview would lose the line breaks of payment details.
                    customer.onAdminChatMessage(order, Texts.blankToNull(e.text()) == null ? e.preview() : e.text());
                }
            }
        }
    }

    /** A switch EXPRESSION, so a new {@code EditKind} cannot be forgotten. */
    private Runnable edited(Order order, OrderEvents.Edited event) {
        return switch (event.kind()) {
            case GIFT -> () -> customer.notifyCustomerGift(
                    order, event.productTitle(), event.variantName(), event.quantity());
            case GIFT_CASE -> () -> customer.notifyCustomerGiftCase(order);
            case DISCOUNT -> () -> {
                if (order.getDiscountMinor() > 0) {
                    customer.notifyCustomerDiscount(order);
                }
            };
            // A paid order that now costs more: TopUpNoticeJobs sends «Потрібна доплата» once the edits are over.
            case COMPOSITION -> () -> {
                if (OrderMoney.topUpNotice(order) == null) {
                    customer.notifyCustomerOrderChanged(order);
                }
            };
            // The same for a paid order with something due online: the job tells the sum, once.
            case PAYMENT -> () -> {
                if (OrderMoney.topUpNotice(order) == null) {
                    customer.notifyCustomerPaymentTerms(order);
                }
            };
            case REPLACED, REMOVED -> () -> customer.notifyCustomerItemTaken(order, event);
            case TRACKING -> () -> customer.notifyCustomerTracking(order);
            // dispatch card refresh only
            case DETAILS, SILENT -> () -> { };
        };
    }
}
