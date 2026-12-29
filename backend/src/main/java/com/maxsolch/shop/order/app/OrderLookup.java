package com.maxsolch.shop.order.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.infra.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reading one order by id for the callers that only need the stored state (no card or detail mapping), plus the
 * two things another module needs to change an order inside its own transaction: the row lock and the save.
 */
@Service
public class OrderLookup {

    private final OrderRepository orderRepository;
    private final OrderOps ops;

    OrderLookup(OrderRepository orderRepository, OrderOps ops) {
        this.orderRepository = orderRepository;
        this.ops = ops;
    }

    /** The order as stored. 404 when there is none. */
    @Transactional(readOnly = true)
    public Order get(byte[] orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_NOT_FOUND_BY_ID));
    }

    /** The customer's orders, newest first (lines load lazily: read inside a transaction). */
    @Transactional(readOnly = true)
    public List<Order> ofUser(long userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /** The order as stored, or empty. */
    @Transactional(readOnly = true)
    public Optional<Order> find(byte[] orderId) {
        return orderRepository.findById(orderId);
    }

    /**
     * The order under the same row lock as every other order change, so edits cannot interleave. Joins the
     * caller's transaction; call it from a {@code @Transactional} method.
     */
    public Order lockForUpdate(byte[] orderId) {
        return ops.lock(orderId);
    }

    /** Saves a changed order (inside the caller's transaction). */
    public Order save(Order order) {
        return orderRepository.save(order);
    }

    /** The order with its lines (online payment builds the basket outside a transaction), or empty. */
    @Transactional(readOnly = true)
    public Optional<Order> findWithItems(byte[] orderId) {
        return orderRepository.findWithItemsById(orderId);
    }

    /**
     * The order itself and those whose money it lives on: merged into it, or whose goods it was exchanged for, however
     * far back. Their payments stay recorded on them.
     */
    @Transactional(readOnly = true)
    public List<byte[]> moneySources(byte[] orderId) {
        Map<String, byte[]> found = new LinkedHashMap<>();
        Deque<byte[]> next = new ArrayDeque<>(List.of(orderId));
        while (!next.isEmpty()) {
            byte[] id = next.poll();
            if (found.putIfAbsent(UuidUtil.toString(id), id) == null) {
                orderRepository.mergedChildren(List.of(id)).forEach(r -> next.add((byte[]) r[1]));
                orderRepository.findById(id).map(Order::getExchangeOfOrderId).ifPresent(next::add);
            }
        }
        return List.copyOf(found.values());
    }

    /** Ids of unpaid orders whose online payment deadline has passed (auto-cancel candidates). */
    @Transactional(readOnly = true)
    public List<byte[]> overdueUnpaidIds(Instant now) {
        return orderRepository.findOverdueUnpaidIds(now);
    }
}
