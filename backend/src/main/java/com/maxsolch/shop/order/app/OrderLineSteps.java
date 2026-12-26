package com.maxsolch.shop.order.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Putting a product into an open order and taking a line out of it, stock included: the steps «Добавить»,
 * «Убрать» and «Заменить» are made of. Runs inside the scenario's transaction, under the order lock.
 */
@Component
class OrderLineSteps {

    private final OrderOps ops;
    private final Products products;
    private final OrderStock stock;
    private final Stock shelf;
    private final OrderGifts gifts;

    /** Nothing changes once Nova Poshta holds the parcel. */
    private final ParcelGuard parcels;
    private final OrderOnlinePayments payments;

    OrderLineSteps(OrderOps ops, Products products, OrderStock stock, Stock shelf, OrderGifts gifts, ParcelGuard parcels,
                   OrderOnlinePayments payments) {
        this.payments = payments;
        this.ops = ops;
        this.products = products;
        this.stock = stock;
        this.shelf = shelf;
        this.gifts = gifts;
        this.parcels = parcels;
    }

    /** The order under a row lock, still open for changes; not while the bank is taking money for its present sum. */
    Order lockEditable(byte[] orderId) {
        Order order = ops.lock(orderId);
        order.requireEditable();
        parcels.requireNotHandedOver(order);
        if (payments.hasPaymentInFlight(orderId)) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_IN_PROGRESS);
        }
        return order;
    }

    static OrderItem line(Order order, long itemId) {
        return order.getItems().stream()
                .filter(i -> i.getId() != null && i.getId() == itemId)
                .findFirst()
                .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_ITEM_NOT_FOUND));
    }

    /** What was put in: a new line, or {@code qtyBefore} units of the same product were already there. */
    record Put(Product product, ProductVariant variant, OrderItem item, int qtyBefore) {

        boolean newLine() {
            return qtyBefore == 0;
        }

        String variantName() {
            return variant == null ? null : variant.getName();
        }

        OrderItem in(Order saved) {
            return OrderLineSteps.saved(saved, item);
        }
    }

    /** The line as saved: {@code save} may have replaced a new line with its persistent copy, only that has an id. */
    static OrderItem saved(Order saved, OrderItem item) {
        return saved.getItems().stream()
                .filter(i -> i.getId() != null && i.isGift() == item.isGift()
                        && i.getPriceMinorSnapshot() == item.getPriceMinorSnapshot()
                        && Arrays.equals(i.getProductId(), item.getProductId())
                        && Arrays.equals(i.getVariantId(), item.getVariantId()))
                .reduce((a, b) -> item.getId() != null ? (item.getId().equals(a.getId()) ? a : b)
                        : a.getId() > b.getId() ? a : b)
                .orElse(item);
    }

    /** Reserves the units and adds them; the same product, variant and gift flag joins the line already there. */
    Put put(Order order, String productId, String variantId, int qty, boolean gift) {
        if (qty < 1) {
            throw new DomainException.BadRequest(OrderError.QUANTITY_TOO_LOW);
        }
        // Locked: this path mutates stock too (an admin adding a gift reserves real units).
        Product product = products.findByIdForUpdate(ops.toBytes(productId, "productId"))
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.PRODUCT_UNKNOWN, productId));
        if (product.isArchived()) {
            throw new DomainException.BadRequest(OrderError.PRODUCT_ARCHIVED, product.getTitle());
        }
        ProductVariant variant = product.hasVariants() ? variantOf(product, variantId) : null;
        byte[] vId = variant == null ? null : variant.getId();
        OrderItem existing = order.getItems().stream()
                .filter(i -> i.isGift() == gift)
                .filter(i -> Arrays.equals(i.getProductId(), product.getId()))
                .filter(i -> Arrays.equals(i.getVariantId(), vId))
                .findFirst().orElse(null);
        int qtyBefore = existing == null ? 0 : existing.getQuantity();
        OrderItem item = existing != null ? existing
                : gift ? OrderItem.gift(order, product.getId(), product.getTitle(), product.getPriceMinor(), qty)
                : OrderItem.sold(order, product.getId(), product.getTitle(), product.getPriceMinor(), qty);
        shelf.reserve(product, variant, qty, item);
        if (existing != null) {
            order.addToLine(existing, qty);
        } else {
            if (variant != null) {
                item.withVariant(variant.getId(), variant.getName());
            }
            order.addLine(item);
        }
        products.save(product);
        return new Put(product, variant, item, qtyBefore);
    }

    private ProductVariant variantOf(Product product, String variantId) {
        if (variantId == null || variantId.isBlank()) {
            throw new DomainException.BadRequest(OrderError.VARIANT_REQUIRED_FOR_PRODUCT, product.getTitle());
        }
        ProductVariant variant = ops.findVariant(product, variantId);
        if (variant == null) {
            throw new DomainException.BadRequest(OrderError.VARIANT_MISMATCH_ITEM, variantId);
        }
        return variant;
    }

    /** The line leaves the order, its units go back on the shelf. */
    void take(Order order, OrderItem item) {
        // A merge may have brought the prize of another case: this order's own case is not touched by it.
        boolean ownPrize = GiftCaseRules.casePrizeLine(order).filter(p -> p == item).isPresent()
                && gifts.casePrizeIs(order.getId(), item.getProductId());
        stock.restoreLine(item);
        order.removeLine(item);
        if (ownPrize) {
            // The case prize is gone: no case left to open.
            order.dropGiftCase();
            gifts.deleteCase(order.getId());
        }
    }

    void resize(Order order, OrderItem item, int newQty) {
        if (newQty != item.getQuantity()) {
            stock.resizeLine(item, newQty - item.getQuantity());
        }
        order.changeQuantity(item, newQty);
    }
}
