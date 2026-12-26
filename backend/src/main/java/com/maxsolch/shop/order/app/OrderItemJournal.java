package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.order.domain.ItemSnapshot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderItemChange;
import com.maxsolch.shop.order.domain.OrderItemChange.Cause;
import com.maxsolch.shop.order.domain.OrderItemChange.Kind;
import com.maxsolch.shop.order.infra.OrderItemChangeRepository;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Writes down every change of an order's lines, in the transaction of the change itself: no change without its
 * record. Lines need their ids, so the callers save the order ({@link OrderOps#saveNow}) first.
 */
@Component
class OrderItemJournal {

    private final OrderItemChangeRepository repository;
    private final OrderOps ops;

    OrderItemJournal(OrderItemChangeRepository repository, OrderOps ops) {
        this.repository = repository;
        this.ops = ops;
    }

    /** A line about to leave (or change): taken before, the line and the case are gone afterwards. */
    record Leaving(ItemSnapshot item, long totalMinor, boolean secret) {
    }

    static Leaving leaving(Order order, OrderItem item) {
        boolean secret = item.isCasePrize() && GiftCaseRules.GIFT_CASE_SEALED.equals(order.getGiftCaseStatus());
        return new Leaving(ItemSnapshot.of(item), order.getTotalMinor(), secret);
    }

    /** Units added by the admin: a new line, or more of the line already there. */
    void added(Order saved, OrderLineSteps.Put put, long totalBefore, Cause cause) {
        OrderItem line = put.in(saved);
        repository.save(change(saved, put.newLine() ? Kind.ADDED : Kind.QUANTITY, totalBefore, cause)
                .before(put.newLine() ? null : ItemSnapshot.of(line, put.qtyBefore()))
                .after(ItemSnapshot.of(line))
                .newLine(put.newLine())
                .customerHidden(leaving(saved, line).secret())
                .build());
    }

    /** The prize of a case the admin gave; a discount prize brings no line. Hidden for good: the customer has the case itself. */
    void casePrizeGiven(Order saved, long totalBefore, String adminName) {
        saved.getItems().stream().filter(OrderItem::isCasePrize).findFirst().ifPresent(line ->
                repository.save(change(saved, Kind.ADDED, totalBefore, new Cause(adminName, null, false))
                        .after(ItemSnapshot.of(line)).newLine(true).customerHidden(true).build()));
    }

    void quantity(Order saved, Leaving before, OrderItem line, Cause cause) {
        if (before.item().getQuantity() == line.getQuantity()) {
            return;
        }
        repository.save(change(saved, Kind.QUANTITY, before.totalMinor(), cause)
                .before(before.item()).after(ItemSnapshot.of(line)).customerHidden(before.secret()).build());
    }

    /** {@code units} of {@code line} stand in the place of what left. */
    void replaced(Order saved, Leaving before, OrderItem line, int units, boolean newLine, Cause cause) {
        repository.save(change(saved, Kind.REPLACED, before.totalMinor(), cause)
                .before(before.item()).after(ItemSnapshot.of(line, units)).newLine(newLine)
                .customerHidden(before.secret()).build());
    }

    void removed(Order saved, Leaving before, Cause cause) {
        repository.save(change(saved, Kind.REMOVED, before.totalMinor(), cause)
                .before(before.item()).customerHidden(before.secret()).build());
    }

    void prizeSwapped(Order saved, Leaving before) {
        repository.save(change(saved, Kind.PRIZE_SWAPPED, before.totalMinor(), Cause.CUSTOMER)
                .before(before.item()).build());
    }

    void sizeChosen(Order saved, Leaving before, OrderItem line) {
        repository.save(change(saved, Kind.VARIANT, before.totalMinor(), Cause.CUSTOMER)
                .before(before.item()).after(ItemSnapshot.of(line)).build());
    }

    /** A line of a merged order: {@code qtyBefore} units of the same goods were on the target already. */
    record MergedLine(OrderItem line, int qtyBefore) {
    }

    /** The whole difference of the total is written on the first line, so the totals still follow one another. */
    void merged(Order saved, byte[] fromOrderId, List<MergedLine> lines, long totalBefore, Cause cause) {
        long before = totalBefore;
        for (MergedLine m : lines) {
            OrderItem line = OrderLineSteps.saved(saved, m.line());
            repository.save(change(saved, Kind.MERGED_IN, before, cause)
                    .before(m.qtyBefore() == 0 ? null : ItemSnapshot.of(line, m.qtyBefore()))
                    .after(ItemSnapshot.of(line)).newLine(m.qtyBefore() == 0)
                    .customerHidden(leaving(saved, line).secret())
                    .fromOrderId(fromOrderId).build());
            before = saved.getTotalMinor();
        }
    }

    private OrderItemChange.OrderItemChangeBuilder change(Order saved, Kind kind, long totalBefore, Cause cause) {
        return OrderItemChange.builder().orderId(saved.getId()).kind(kind)
                .totalBeforeMinor(totalBefore).totalAfterMinor(saved.getTotalMinor())
                .cause(cause).createdAt(ops.now());
    }
}
