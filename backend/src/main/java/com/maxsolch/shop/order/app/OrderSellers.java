package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import com.maxsolch.shop.seller.domain.Seller;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Hands an order over to another legal seller (ФОП) while nothing was done in the first one's name: no waybill, no
 * money in a cashier the new one does not use. Picking another main seller moves no order by itself.
 */
@Service
public class OrderSellers {

    private final OrderRepository orders;
    private final Sellers sellers;
    private final OrderOnlinePayments payments;
    private final OrderSellerChange change;

    OrderSellers(OrderRepository orders, Sellers sellers, OrderOnlinePayments payments, OrderSellerChange change) {
        this.orders = orders;
        this.sellers = sellers;
        this.payments = payments;
        this.change = change;
    }

    /** @param stayed the orders that could not be handed over, each with its reason */
    public record Moved(int moved, List<String> stayed) {
    }

    public Order change(String orderId, String toSellerId) {
        Seller to = sellers.require(toSellerId);
        return change(UuidUtil.toBytes(orderId), null, to);
    }

    /** Every order of {@code from} without a waybill, one by one: a blocked one stays and is named. */
    public Moved moveUnshipped(String from, String to) {
        Seller source = sellers.require(from);
        Seller target = sellers.require(to);
        int moved = 0;
        List<String> stayed = new ArrayList<>();
        for (byte[] id : unshipped(UuidUtil.toBytes(source.id()))) {
            try {
                change(id, source, target);
                moved++;
            } catch (DomainException e) {
                stayed.add("#" + OrderMerge.shortId(id) + ": " + e.getMessage());
            }
        }
        return new Moved(moved, stayed);
    }

    /** Open orders of the seller still without a waybill. */
    public int toShip(byte[] sellerId) {
        return unshipped(sellerId).size();
    }

    /**
     * Writes down the main seller in the orders that have none (placed by the version before V117 during a release or
     * after a rollback), so that picking another main one does not take them along.
     */
    @Transactional
    public int assignSellerless() {
        return orders.assignSellerless(UuidUtil.toBytes(sellers.main().id()));
    }

    public boolean hasAny(byte[] sellerId) {
        return orders.existsBySellerId(sellerId);
    }

    private List<byte[]> unshipped(byte[] sellerId) {
        return orders.findUnshippedOf(sellerId, sellers.of(sellerId).main());
    }

    /** The open payment pages are closed first: a customer must not pay the seller that has just given the order away. */
    private Order change(byte[] orderId, @Nullable Seller expected, Seller to) {
        return payments.changingSum(orderId, () -> change.handOver(orderId, expected, to));
    }
}
