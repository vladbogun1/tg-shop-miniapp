package com.maxsolch.shop.order.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;

import com.maxsolch.shop.order.domain.ItemSnapshot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderItemChange.Cause;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.promo.domain.PromoDiscount;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What an admin changes in an order that has not shipped: add a gift or a line, change a quantity, apply or clear
 * a discount (goods leaving the order: {@link OrderItemSwap}). Each change reserves or returns the stock, recomputes the totals and
 * tells the customer when the admin asked to.
 */
@Service
public class OrderEditing {

    private final OrderOps ops;
    private final OrderRepository orderRepository;
    private final OrderLineSteps lines;
    private final OrderItemJournal journal;
    private final DomainEvents events;
    private final OrderPromos promos;

    OrderEditing(OrderOps ops, OrderRepository orderRepository, OrderLineSteps lines, OrderItemJournal journal,
                 DomainEvents events, OrderPromos promos) {
        this.ops = ops;
        this.orderRepository = orderRepository;
        this.lines = lines;
        this.journal = journal;
        this.events = events;
        this.promos = promos;
    }

    /**
     * Admin adds a product (at its price) or a FREE gift (price 0, so total/COD do not change): the units are
     * reserved, the same product+variant joins the line already there.
     * READ_COMMITTED for the reason in {@link OrderItemSwap}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderChange addItem(byte[] orderId, String productId, String variantId, int qty,
                               boolean gift, boolean notifyCustomer, String adminName) {
        Order order = lines.lockEditable(orderId);
        long totalBefore = order.getTotalMinor();
        OrderLineSteps.Put put = lines.put(order, productId, variantId, qty, gift);
        ops.settleIfFree(order);
        Order saved = ops.saveNow(order);
        journal.added(saved, put, totalBefore, new Cause(adminName, null, notifyCustomer && reachable(saved)));
        events.publish(new OrderEvents.Edited(
                saved.getId(),
                gift ? OrderEvents.EditKind.GIFT : OrderEvents.EditKind.COMPOSITION,
                notifyCustomer,
                put.product().getTitle(),
                put.variantName(),
                qty));
        return new OrderChange(saved, (gift ? "подарок " : "") + ItemSnapshot.of(put.in(saved), qty).label()
                + OrderItemSwap.totals(totalBefore, saved.getTotalMinor()));
    }

    /** Admin changes an item quantity, reserving/releasing stock by the delta. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderChange changeItemQuantity(byte[] orderId, long itemId, int newQty, boolean notifyCustomer,
                                          String adminName) {
        Order order = lines.lockEditable(orderId);
        if (newQty < 1) {
            throw new DomainException.BadRequest(OrderError.QUANTITY_TOO_LOW_USE_REMOVE);
        }
        OrderItem item = OrderLineSteps.line(order, itemId);
        OrderItemJournal.Leaving before = OrderItemJournal.leaving(order, item);
        lines.resize(order, item, newQty);
        ops.settleIfFree(order);
        Order saved = orderRepository.save(order);
        journal.quantity(saved, before, item, new Cause(adminName, null, notifyCustomer && reachable(saved)));
        events.publish(OrderEvents.Edited.of(
                saved.getId(), OrderEvents.EditKind.COMPOSITION, notifyCustomer));
        return new OrderChange(saved, ItemSnapshot.of(item, 1).label() + ": " + before.item().getQuantity() + " → " + newQty
                + " шт." + OrderItemSwap.totals(before.totalMinor(), saved.getTotalMinor()));
    }

    /** Admin applies / updates / removes a discount: an existing promo code, or a manual amount/percent. */
    @Transactional
    public Order applyDiscount(byte[] orderId, String promoCode, Long amountMinor,
                               Integer percent, boolean clear, boolean notifyCustomer) {
        Order order = lines.lockEditable(orderId);
        long subtotal = OrderMoney.subtotalMinor(order);

        // Release any previous REAL promo usage before re-applying.
        promos.release(order.getPromoCode());

        long discount = 0;
        if (clear) {
            order.labelPromo(null);
        } else if (promoCode != null && !promoCode.isBlank()) {
            // An admin applying a code by hand is a deliberate decision, so customers' half-hour
            // holds do not stand in their way, only the code own usage limit does.
            // The order customer is passed for the owner check of personal codes (V44).
            PromoCode p = promos.resolve(promoCode, order.getUserId(), false);
            discount = promos.discountFor(p, order, promos.lowMarginMinor(order));
            promos.countUse(p);
            order.labelPromo(p.getCode());
        } else if (amountMinor != null && amountMinor > 0) {
            discount = Math.min(amountMinor, subtotal);
            order.labelPromo("Ручная скидка");
        } else if (percent != null && percent > 0) {
            int pc = Math.min(percent, 100);
            discount = Money.percentOf(subtotal, pc);
            order.labelPromo("Ручная скидка " + pc + "%");
        } else {
            order.labelPromo(null);
        }

        // The guaranteed discount of the gift case stays: the customer chose it instead of a case.
        order.applyDiscount(discount);
        ops.settleIfFree(order);
        Order saved = orderRepository.save(order);
        events.publish(OrderEvents.Edited.of(
                saved.getId(), OrderEvents.EditKind.DISCOUNT, notifyCustomer));
        return saved;
    }

    /** «Сообщили» is written only about a customer the shop can write to (Telegram, a guest's e-mail). */
    private static boolean reachable(Order order) {
        return order.isGuest() || (order.getTgUserId() != null && order.getTgUserId() > 0);
    }
}
