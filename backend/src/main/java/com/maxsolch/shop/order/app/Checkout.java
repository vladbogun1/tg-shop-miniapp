package com.maxsolch.shop.order.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;

import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.promo.domain.PromoDiscount;
import com.maxsolch.shop.cart.app.CartService;
import com.maxsolch.shop.cart.domain.CartRules;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.DeliveryTarget;
import com.maxsolch.shop.order.domain.OrderBuyer;
import com.maxsolch.shop.order.domain.RecipientName;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderMoneyMovement;
import com.maxsolch.shop.order.domain.OrderSource;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.catalog.domain.LineKey;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.order.infra.OrderProperties;
import com.maxsolch.shop.customer.app.Customers;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.seller.app.SellerChoice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Placing an order: availability and variants, promo, stock reservation, delivery and payment snapshots, the
 * gift for the sum, the cart cleared. An admin may also type a sale in (already paid, no deadline).
 *
 * <p>Telegram notifications are not sent from here: the scenario publishes {@link OrderEvents} and
 * {@code OrderNotificationListener} delivers them after the transaction commits, so no database
 * connection or stock row lock is ever held across a network call to Telegram.
 */
@Service
public class Checkout {

    /** One product (variant) per order, all its lines together; the cart itself stops at 99. */
    static final int MAX_LINE_QUANTITY = 1000;

    private final OrderRepository orderRepository;
    private final Products productRepository;
    private final OrderPaymentOptions paymentOptions;
    private final DomainEvents events;
    private final OrderPromos promos;
    private final CartService cartService;
    private final Messages messages;
    private final OrderStock stock;
    private final Stock shelf;
    /** Money received on an order: a manual order may be created already paid. */
    private final OrderPayments payments;
    /** The gift for the order sum / the gift case. */
    private final OrderGifts gifts;
    private final OrderOps ops;
    /** Drawing and placing the gift of the order sum. */
    private final OrderGiftPrizes giftPrizes;
    private final OrderProperties props;
    /** The buyer's row lock: see {@link Customers#lockForUpdate}. */
    private final Customers customers;
    /** Recipient, Nova Poshta address and «при отриманні» (checkout v2). */
    private final SellerChoice sellerChoice;
    private final CheckoutDelivery delivery;

    Checkout(OrderRepository orderRepository,
                        Products productRepository,
                        OrderPaymentOptions paymentOptions,
                        DomainEvents events,
                        OrderPromos promos,
                        CartService cartService,
                        Messages messages,
                        OrderStock stock,
                        Stock shelf,
                        OrderPayments payments,
                        OrderGifts gifts,
                        OrderOps ops,
                        OrderGiftPrizes giftPrizes,
                        OrderProperties props,
                        Customers customers,
                        CheckoutDelivery delivery, SellerChoice sellerChoice) {
        this.sellerChoice = sellerChoice;
        this.customers = customers;
        this.delivery = delivery;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentOptions = paymentOptions;
        this.events = events;
        this.promos = promos;
        this.cartService = cartService;
        this.messages = messages;
        this.stock = stock;
        this.shelf = shelf;
        this.payments = payments;
        this.gifts = gifts;
        this.ops = ops;
        this.giftPrizes = giftPrizes;
        this.props = props;
    }

    /**
     * Validate availability + variants, resolve/apply promo (fixed beats percent), decrement
     * stock (variant + product rollup), snapshot delivery & payment, persist with status NEW,
     * then notify (channel card + optional customer DM).
     */
    @Transactional
    public Order createOrder(CreateOrderCommand cmd) {
        // Two orders of one person at once would both see the whole monthly gift limit left: serialise them
        // on the buyer's row, before anything is read (an admin's manual order has one only for a known Telegram id).
        if (cmd.userId() != null) {
            customers.lockForUpdate(cmd.userId());
        }
        if (cmd.items() == null || cmd.items().isEmpty()) {
            throw new DomainException.BadRequest(OrderError.NO_ITEMS);
        }

        DeliveryMethod deliveryMethod = parseDelivery(cmd.deliveryMethod());
        Map<String, AccLine> acc = accumulateLines(cmd);
        Order order = newOrder(cmd, deliveryMethod);

        List<Product> toSave = new ArrayList<>();
        // Lock products in a deterministic order (by id): two concurrent orders touching the same
        // pair of products would otherwise be able to deadlock against each other.
        List<AccLine> lines = new ArrayList<>(acc.values());
        lines.sort(Comparator.comparing(l -> l.productId));
        // The gift for the order sum is locked in the same id order, up front: taking its row after
        // the cart's could deadlock with an order that has the gift product in its cart.
        // An exchange replacement (CHOICE_NONE) earns no gift: the goods were paid for in the first order.
        Optional<OrderGifts.ThresholdPlan> giftCfg = OrderGifts.CHOICE_NONE.equalsIgnoreCase(String.valueOf(cmd.giftChoice()))
                ? Optional.empty() : gifts.thresholdPlan();
        Map<String, Optional<Product>> locked = lockProducts(lines, giftCfg);
        for (AccLine line : lines) {
            toSave.add(reserveLine(order, line, locked, cmd.userId()));
        }

        delivery.checkPostomatFits(order, cmd);
        long lowMarginMinor = applyPromo(order, cmd);
        delivery.checkOnDeliveryLimits(order, cmd.userId());

        // The gift for the order sum (docs/GIFT-CASE.md), against the total after the discount: the
        // tier's guaranteed discount (the customer's choice) or its case — the prize is drawn now.
        boolean lowMargin = lowMarginMinor > 0;
        Consumer<byte[]> drawn = giftCfg.map(g -> giftPrizes.applyThresholdGift(order, g, cmd.giftChoice(), locked, toSave, lowMargin))
                .orElse(null);

        order.settleIfFree(ops.now());
        order.sellThrough(sellerChoice.forNewOrder(order.getTotalMinor()));

        productRepository.saveAll(toSave);
        Order saved = orderRepository.save(order);
        stock.onOrderPlaced(cmd.userId(), saved);
        if (drawn != null) {
            drawn.accept(saved.getId());
        }

        // The ordered lines leave the customer's server cart in the same transaction, so every
        // device sees them gone at once — and a failed order leaves the cart untouched.
        if (cmd.userId() != null) {
            cartService.removeOrdered(cmd.userId(), saved.getItems().stream()
                    .map(i -> CartRules.LineKey.of(i.getProductId(), i.getVariantId()))
                    .toList());
        }

        // Telegram is contacted only after this transaction commits (see
        // OrderNotificationListener): otherwise the DB connection and the stock row locks stay
        // held for the whole API round trip, and a customer could be told about an order that
        // then failed to save.
        events.publish(new OrderEvents.Created(saved.getId()));
        return saved;
    }

    /** Duplicate (productId, variantId) lines accumulated into a single requested quantity. */
    private static Map<String, AccLine> accumulateLines(CreateOrderCommand cmd) {
        Map<String, AccLine> acc = new LinkedHashMap<>();
        for (CreateOrderCommand.Line line : cmd.items()) {
            if (line.quantity() <= 0) {
                throw new DomainException.BadRequest(OrderError.QUANTITY_NOT_POSITIVE);
            }
            String key = LineKey.of(line.productId(), line.variantId());
            AccLine acc1 = acc.computeIfAbsent(key, k -> new AccLine(line.productId(), line.variantId()));
            // long: many copies of one line must not wrap around int into a small (or negative) quantity
            long sum = (long) acc1.quantity + line.quantity();
            if (sum > MAX_LINE_QUANTITY) {
                throw new DomainException.BadRequest(OrderError.QUANTITY_TOO_HIGH, MAX_LINE_QUANTITY);
            }
            acc1.quantity = (int) sum;
        }
        return acc;
    }

    /** The new order with its buyer, delivery target and payment option snapshot - no lines yet. */
    private Order newOrder(CreateOrderCommand cmd, DeliveryMethod deliveryMethod) {
        Order order = new Order();
        CheckoutDelivery.Recipient recipient = delivery.recipient(cmd, deliveryMethod);
        order.placeBy(new OrderBuyer(cmd.userId(), cmd.tgUserId(), cmd.tgUsername(),
                recipient.customerName(), required(cmd.phone(), "phone"), cmd.comment()),
                cmd.source());
        order.nameRecipient(recipient.parts());
        order.deliverTo(delivery.target(cmd, deliveryMethod));
        delivery.keepShownPrice(order, cmd.np());

        // Payment option snapshot: online (in full, or a prepayment with the rest cash on delivery; the
        // clock to pay starts here) or «при отриманні» when it is switched on.
        if (cmd.paymentOptionId() == null || cmd.paymentOptionId().isBlank()) {
            throw new DomainException.BadRequest(OrderError.PAYMENT_METHOD_REQUIRED);
        }
        OrderPaymentOptions.Option po = paymentOptions.findActive(ops.toBytes(cmd.paymentOptionId(), "paymentOptionId"))
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.PAYMENT_METHOD_UNKNOWN));
        delivery.choosePayment(order, po,
                ops.now().plus(Duration.ofHours(Math.max(1, props.getPayment().getDueHours()))));
        return order;
    }

    /** The cart's products and the gift's, locked FOR UPDATE in id order. */
    private Map<String, Optional<Product>> lockProducts(List<AccLine> lines, Optional<OrderGifts.ThresholdPlan> giftCfg) {
        Map<String, Optional<Product>> locked = new HashMap<>();
        java.util.SortedSet<String> lockIds = new java.util.TreeSet<>();
        lines.forEach(l -> lockIds.add(l.productId));
        giftCfg.ifPresent(g -> lockIds.addAll(g.productIds()));
        for (String id : lockIds) {
            // FOR UPDATE: the stock check and the decrement below must not interleave with another
            // checkout, or both orders pass "one left in stock" and the shop oversells.
            locked.put(id, productRepository.findByIdForUpdate(ops.toBytes(id, "productId")));
        }
        return locked;
    }

    /** One cart line checked, reserved on the shelf and added to the order; returns its product to save. */
    private Product reserveLine(Order order, AccLine line, Map<String, Optional<Product>> locked, Long userId) {
        Product product = locked.get(line.productId)
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.PRODUCT_UNKNOWN_IN_CART));
        if (!product.isActive() || product.isArchived()) {
            throw new DomainException.BadRequest(OrderError.PRODUCT_UNAVAILABLE, product.getTitle());
        }

        OrderItem item = OrderItem.sold(order, product.getId(), product.getTitle(), product.getPriceMinor(), line.quantity);

        boolean hasVariants = product.hasVariants();
        ProductVariant variant = null;
        if (line.variantId != null && !line.variantId.isBlank()) {
            variant = ops.findVariant(product, line.variantId);
            if (variant == null) {
                throw new DomainException.BadRequest(OrderError.VARIANT_MISMATCH, product.getTitle());
            }
            item.withVariant(variant.getId(), variant.getName());
        } else if (hasVariants) {
            throw new DomainException.BadRequest(OrderError.VARIANT_REQUIRED, product.getTitle());
        }
        shelf.requireAvailable(product, variant, line.quantity, userId);
        shelf.reserve(product, variant, line.quantity, item);

        order.addLine(item);
        return product;
    }

    /** Promo (fixed amount takes priority over percent), then the order priced; returns the low-margin part. */
    private long applyPromo(Order order, CreateOrderCommand cmd) {
        long discount = 0;
        PromoCode promo = promos.resolve(cmd.promoCode(), cmd.tgUserId(), true);
        long lowMarginMinor = promos.lowMarginMinor(order);
        if (promo != null) {
            discount = promos.discountFor(promo, order, lowMarginMinor);
            order.labelPromo(promo.getCode());
            promos.countUse(promo);
            if (cmd.tgUserId() != null) {
                promos.consumeHold(promo, cmd.tgUserId());
            }
        }

        order.priceWith(discount);
        return lowMarginMinor;
    }

    /**
     * A sale the admin types in (V68): the checkout rules, source ADMIN, no payment deadline (the
     * admin agreed on the payment with the buyer), and what was already received goes to the money
     * journal with its channel.
     */
    @Transactional
    public Order createAdminOrder(CreateOrderCommand cmd, long paidMinor, OrderMoneyMovement.Channel channel,
                                  String adminName, String note) {
        Order order = createOrder(ownedByKnownBuyer(cmd));
        order.dropPaymentDeadline();
        orderRepository.save(order);
        if (paidMinor > 0) {
            return payments.markPaid(order.getId(), paidMinor, channel, adminName,
                    note == null || note.isBlank() ? "оплата при ручном заказе" : note);
        }
        return order;
    }

    /**
     * A manual order (or an exchange replacement) for a Telegram id that has an account becomes that account's
     * order: it shows in «Мої замовлення» on the site and in the Mini App, which list orders by account, and counts
     * toward the buyer's limits like an order they placed. An unknown id stays a contact only (the bot still writes).
     */
    private CreateOrderCommand ownedByKnownBuyer(CreateOrderCommand cmd) {
        if (cmd.userId() != null || cmd.tgUserId() == null) {
            return cmd;
        }
        return customers.findById(cmd.tgUserId())
                .map(u -> cmd.withBuyer(u.getTelegramUserId(),
                        cmd.tgUsername() != null ? cmd.tgUsername() : u.getUsername()))
                .orElse(cmd);
    }

    /**
     * The replacement order of an exchange: the same customer and address as {@code original}, the given goods, no
     * gift and no payment deadline, ordered the admin way. What the returned goods were paid for is moved to it by
     * the caller.
     */
    @Transactional
    public Order createExchangeOrder(Order original, List<CreateOrderCommand.Line> goods, String adminName) {
        Order child = createAdminOrder(new CreateOrderCommand(
                null, original.getTgUserId(), original.getTgUsername(), goods,
                original.getCustomerName(), original.getPhone(), null, null,
                original.getDeliveryMethod() == null ? null : original.getDeliveryMethod().name(),
                original.getNpCityRef(), original.getNpCityName(), original.getNpWarehouseRef(),
                original.getNpWarehouseName(), exchangePaymentOptionId(original), OrderSource.ADMIN,
                OrderGifts.CHOICE_NONE, exchangeDetails(original)), 0, OrderMoneyMovement.Channel.OTHER, adminName, null);
        child.sellThrough(original.getSellerId());
        return orderRepository.save(child);
    }

    /** The original's courier address and split name, so the replacement goes where the original went. */
    private static CreateOrderCommand.NpDetails exchangeDetails(Order original) {
        DeliveryTarget t = original.deliveryTarget();
        RecipientName r = original.recipientName();
        return new CreateOrderCommand.NpDetails(t.serviceType() == null ? null : t.serviceType().name(),
                t.npStreetRef(), t.npStreetName(), t.npBuilding(), t.npFlat(),
                r == null ? null : r.lastName(), r == null ? null : r.firstName(), r == null ? null : r.middleName());
    }

    /**
     * Payment option of an exchange replacement: the original order's while it is still offered for this delivery,
     * otherwise the first active one that is (the rest of a dearer replacement is collected through it).
     */
    public String exchangePaymentOptionId(Order original) {
        String deliveryKey = CheckoutDelivery.deliveryKey(original);
        if (original.getPaymentOptionId() != null) {
            // «При отриманні» is not carried over: the replacement would count against the original's open limit.
            Optional<OrderPaymentOptions.Option> po = paymentOptions.findActive(original.getPaymentOptionId())
                    .filter(o -> !o.onDelivery() && o.allowsDelivery(deliveryKey));
            if (po.isPresent()) {
                return UuidUtil.toString(po.get().id());
            }
        }
        return paymentOptions.firstActive(deliveryKey)
                .map(po -> UuidUtil.toString(po.id()))
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.NO_ACTIVE_PAYMENT_METHOD));
    }

    private DeliveryMethod parseDelivery(String value) {
        if (value == null || value.isBlank()) {
            throw new DomainException.BadRequest(OrderError.DELIVERY_REQUIRED);
        }
        try {
            return DeliveryMethod.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new DomainException.BadRequest(OrderError.DELIVERY_UNKNOWN, value);
        }
    }

    private String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new DomainException.BadRequest(OrderError.FIELD_REQUIRED, ops.fieldLabel(field));
        }
        return value.trim();
    }

    private static final class AccLine {
        final String productId;
        final String variantId;
        int quantity;

        AccLine(String productId, String variantId) {
            this.productId = productId;
            this.variantId = variantId;
        }
    }
}
