package com.maxsolch.shop.order.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.order.app.OrderItemJournal.Leaving;
import com.maxsolch.shop.order.domain.ItemChangeReason;
import com.maxsolch.shop.order.domain.ItemSnapshot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderItemChange.Cause;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.stream.Stream;

/**
 * «Заменить» and «Убрать» in an open order: the goods leave with a reason and, for a replacement, with a link to
 * what stands there now. One transaction, one journal record, one message to the customer; when the new product is
 * short, the order stays as it was.
 *
 * <p>READ_COMMITTED: the order is read before the product row is locked, and under REPEATABLE READ that first read
 * would freeze the snapshot - the stock of variants and lots would be seen as it was before the wait.
 */
@Service
public class OrderItemSwap {

    /** What the admin said about the change. */
    public record Note(ItemChangeReason reason, boolean notifyCustomer) {
        public static final Note NONE = new Note(null, false);
    }

    /** The product that goes in instead; {@code variantId} null for a product without variants. */
    public record NewGoods(String productId, String variantId, int quantity) {
    }

    private final OrderOps ops;
    private final OrderLineSteps lines;
    private final Products products;
    private final OrderItemJournal journal;
    private final DomainEvents events;

    OrderItemSwap(OrderOps ops, OrderLineSteps lines, Products products, OrderItemJournal journal, DomainEvents events) {
        this.ops = ops;
        this.lines = lines;
        this.products = products;
        this.journal = journal;
        this.events = events;
    }

    /** A gift is replaced by a gift, a sold line by one at the current price. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderChange replace(byte[] orderId, long itemId, NewGoods goods, Note note, String adminName) {
        Order order = lines.lockEditable(orderId);
        OrderItem old = OrderLineSteps.line(order, itemId);
        if (old.isCasePrize()) {
            throw new DomainException.BadRequest(OrderError.CASE_PRIZE_NOT_REPLACEABLE);
        }
        byte[] newProduct = ops.toBytes(goods.productId(), "productId");
        byte[] newVariant = goods.variantId() == null || goods.variantId().isBlank() ? null
                : ops.toBytes(goods.variantId(), "variantId");
        if (Arrays.equals(newProduct, old.getProductId()) && Arrays.equals(newVariant, old.getVariantId())) {
            throw new DomainException.BadRequest(OrderError.REPLACED_BY_SAME);
        }
        // Both product rows in id order, like the checkout: two orders swapping A for B and B for A cannot deadlock.
        Stream.of(old.getProductId(), newProduct).map(UuidUtil::toString).distinct().sorted()
                .forEach(id -> products.findByIdForUpdate(UuidUtil.toBytes(id)));
        Leaving before = OrderItemJournal.leaving(order, old);
        OrderLineSteps.Put put = lines.put(order, goods.productId(), goods.variantId(), goods.quantity(), old.isGift());
        if (put.item() == old) {
            // A variant id sent for goods without variants gets past the check above.
            throw new DomainException.BadRequest(OrderError.REPLACED_BY_SAME);
        }
        if (put.item().isCasePrize()) {
            throw new DomainException.BadRequest(OrderError.CASE_PRIZE_NOT_REPLACEABLE);
        }
        lines.take(order, old);
        ops.settleIfFree(order);
        Order saved = ops.saveNow(order);
        Cause cause = cause(saved, note, adminName, before.secret());
        OrderItem line = put.in(saved);
        journal.replaced(saved, before, line, goods.quantity(), put.newLine(), cause);
        return tell(saved, before, line, goods.quantity(), cause);
    }

    /**
     * @param replacedBy the line of this order that stands in the place of the removed one («Это замена?» — «Да»);
     *                   null = the goods just leave
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderChange remove(byte[] orderId, long itemId, Long replacedBy, Note note, String adminName) {
        Order order = lines.lockEditable(orderId);
        OrderItem old = OrderLineSteps.line(order, itemId);
        OrderItem instead = replacedBy == null ? null : OrderLineSteps.line(order, replacedBy);
        if (instead != null && (instead == old || instead.isCasePrize() || old.isCasePrize())) {
            throw new DomainException.BadRequest(OrderError.REPLACED_BY_SAME);
        }
        Leaving before = OrderItemJournal.leaving(order, old);
        lines.take(order, old);
        ops.settleIfFree(order);
        Order saved = ops.saveNow(order);
        Cause cause = cause(saved, note, adminName, before.secret());
        if (instead == null) {
            journal.removed(saved, before, cause);
            return tell(saved, before, null, 0, cause);
        }
        journal.replaced(saved, before, instead, instead.getQuantity(), false, cause);
        return tell(saved, before, instead, instead.getQuantity(), cause);
    }

    /** The prize of a sealed case stays a secret whatever the admin ticked. */
    private static Cause cause(Order order, Note note, String adminName, boolean secret) {
        boolean reachable = order.isGuest() || (order.getTgUserId() != null && order.getTgUserId() > 0);
        return new Cause(adminName, note.reason(), note.notifyCustomer() && reachable && !secret);
    }

    private OrderChange tell(Order saved, Leaving before, OrderItem instead, int units, Cause cause) {
        OrderEvents.Taken taken = new OrderEvents.Taken(before.item().getTitle(), before.item().getVariantName(),
                before.item().getQuantity(), cause.reason());
        events.publish(instead == null
                ? new OrderEvents.Edited(saved.getId(), OrderEvents.EditKind.REMOVED, cause.customerNotified(),
                        null, null, 0, taken)
                : new OrderEvents.Edited(saved.getId(), OrderEvents.EditKind.REPLACED, cause.customerNotified(),
                        instead.getTitleSnapshot(), instead.getVariantNameSnapshot(), units, taken));
        String what = instead == null ? before.item().label()
                : before.item().label() + " → " + ItemSnapshot.of(instead, units).label();
        return new OrderChange(saved, what + totals(before.totalMinor(), saved.getTotalMinor())
                + (cause.reason() == null ? "" : "; " + cause.reason().label())
                + (cause.customerNotified() ? "; покупателю сообщили" : ""));
    }

    static String totals(long before, long after) {
        return before == after ? "" : "; итого " + MoneyFormat.uah(before) + " → " + MoneyFormat.uah(after);
    }
}
