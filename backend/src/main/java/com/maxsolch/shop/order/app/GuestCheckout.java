package com.maxsolch.shop.order.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderSource;
import com.maxsolch.shop.order.infra.GuestOrderStore;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.i18n.AppLocale;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The checkout of a customer who is not signed in: an e-mail instead of an account. Nobody vouches for this buyer,
 * so the order is held for an hour only, must be paid online (in full or a prepayment, the rest on delivery), goes to
 * a Nova Poshta branch, and the number of unpaid ones is capped. {@link Checkout} places it like any other order.
 *
 * <p>Not {@code @Transactional}: the limits are counted and the order is placed under one database lock, which has
 * to outlive the transaction.
 */
@Service
public class GuestCheckout {

    public static final Duration PAY_WITHIN = Duration.ofMinutes(60);
    static final int MAX_PER_PRODUCT = 2;
    static final int MAX_UNITS = 5;
    static final int MAX_UNPAID_PER_PHONE = 2;
    static final int MAX_UNPAID_IN_SHOP = 10;
    static final int MAX_PER_IP = 5;
    static final Duration IP_WINDOW = Duration.ofMinutes(15);
    private static final int MIN_KEY = 16;
    private static final Duration LOCK_FOR = Duration.ofMinutes(1);
    private static final Duration LOCK_WAIT = Duration.ofSeconds(8);

    /** What the site needs to offer it. */
    public record Offer(boolean enabled, int payWithinMinutes, int maxPerProduct, int maxUnits) {
    }

    /** @param order the order as a command; the buyer, the source and the gift are decided here */
    public record Draft(String email, String locale, String ip, CreateOrderCommand order) {
    }

    /** @param session the value of the cookie that opens the order in this browser */
    public record Placed(String orderId, long amountDueMinor, String session) {
    }

    private final Checkout checkout;
    private final OrderPaymentOptions paymentOptions;
    private final PaymentEligibility eligibility;
    private final OrderOnlinePayments payments;
    private final OrderGuard guard;
    private final OrderLookup orders;
    private final OrderGuestRepository guests;
    private final GuestOrderStore store;
    private final GuestLinks links;
    private final GuestMail mail;
    private final SettingsService settings;
    private final ActivityLog activity;
    private final DbLocks locks;
    private final Clock clock;
    private final TransactionTemplate tx;

    GuestCheckout(Checkout checkout, OrderPaymentOptions paymentOptions, PaymentEligibility eligibility,
                  OrderOnlinePayments payments, OrderGuard guard, OrderLookup orders, OrderGuestRepository guests, GuestOrderStore store, GuestLinks links,
                  GuestMail mail, SettingsService settings, ActivityLog activity, DbLocks locks, Clock clock,
                  PlatformTransactionManager txManager) {
        this.checkout = checkout;
        this.paymentOptions = paymentOptions;
        this.eligibility = eligibility;
        this.payments = payments;
        this.guard = guard;
        this.orders = orders;
        this.guests = guests;
        this.store = store;
        this.links = links;
        this.mail = mail;
        this.settings = settings;
        this.activity = activity;
        this.locks = locks;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    public Offer offer() {
        return new Offer(enabled(), (int) PAY_WITHIN.toMinutes(), MAX_PER_PRODUCT, MAX_UNITS);
    }

    private boolean enabled() {
        return settings.getBool(GuestSettings.GUEST_ENABLED) && mail.enabled() && payments.enabled();
    }

    /**
     * @param idempotencyKey random, made by the browser for this attempt: a repeat gives the same order back, and
     *                       with it the session, so it must not be guessable
     */
    public Placed place(String idempotencyKey, Draft draft) {
        String key = OrderIdempotencyService.normalize(idempotencyKey);
        if (key == null || key.length() < MIN_KEY) {
            throw new DomainException.BadRequest(OrderError.GUEST_KEY_REQUIRED);
        }
        byte[] keyHash = links.hashKey(key);
        // Before the switch: an order placed a moment before it was turned off is still this customer's.
        Optional<Placed> before = placedBefore(keyHash);
        if (before.isPresent()) {
            return before.get();
        }
        try {
            if (!enabled()) {
                throw new DomainException.Conflict(OrderError.GUEST_DISABLED);
            }
            String email = Letter.address(draft.email());
            requireAllowed(email, draft.order());
            try (DbLocks.Held ignored = locks.lockWaiting("guest-checkout", LOCK_FOR, LOCK_WAIT)
                    .orElseThrow(() -> new DomainException.TooManyRequests(OrderError.GUEST_BUSY, LOCK_WAIT.toSeconds()))) {
                // The same attempt sent twice at once: the first one has finished by now.
                Optional<Placed> twin = placedBefore(keyHash);
                return twin.isPresent() ? twin.get() : placeLocked(keyHash, email, draft);
            }
        } catch (RuntimeException e) {
            activity.record(ActivityLog.Entry.of(ActivityLog.SITE, "ORDER_FAILED")
                    .text("Заказ без входа не оформлен: " + e.getMessage())
                    .detail("items", draft.order().items().size()).rejected(e));
            throw e;
        }
    }

    private Optional<Placed> placedBefore(byte[] keyHash) {
        return guests.findByIdemKeyHash(keyHash).map(g -> {
            // Later, or after the address was corrected, the key opens nothing: the letter does.
            if (g.getLinkVersion() != 1 || g.getCreatedAt().plus(PAY_WITHIN).isBefore(clock.instant())) {
                throw new DomainException.Conflict(OrderError.GUEST_SESSION_REQUIRED);
            }
            return placed(orders.get(g.getOrderId()), g);
        });
    }

    private Placed placed(Order order, OrderGuest guest) {
        return new Placed(UuidUtil.toString(order.getId()), OrderMoney.amountDueMinor(order), links.session(guest, true));
    }

    private void requireAllowed(String email, CreateOrderCommand o) {
        if (email == null) {
            throw new DomainException.BadRequest(OrderError.GUEST_EMAIL_INVALID);
        }
        if (!OrderGuest.isPhone(o.phone())) {
            throw new DomainException.BadRequest(OrderError.GUEST_PHONE_INVALID);
        }
        guard.checkUnits(o.items(), MAX_PER_PRODUCT, MAX_UNITS);
        boolean doors = o.np() != null && NpServiceType.DOORS.name().equalsIgnoreCase(o.np().serviceType());
        if (!DeliveryMethod.NOVA_POSHTA.name().equalsIgnoreCase(o.deliveryMethod()) || doors) {
            throw new DomainException.BadRequest(OrderError.GUEST_BRANCH_ONLY);
        }
        OrderPaymentOptions.Option payBy = option(o.paymentOptionId()).filter(p -> !p.onDelivery())
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.GUEST_ONLINE_ONLY));
        eligibility.requireGuestAllowed(o.phone(), payBy);
    }

    private Optional<OrderPaymentOptions.Option> option(String id) {
        try {
            return id == null ? Optional.empty() : paymentOptions.findActive(UuidUtil.toBytes(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private Placed placeLocked(byte[] keyHash, String email, Draft draft) {
        Instant now = clock.instant();
        byte[] ipHash = links.hashIp(draft.ip());
        if (store.createdFromIp(ipHash, now.minus(IP_WINDOW)) >= MAX_PER_IP
                || store.openUnpaid() >= MAX_UNPAID_IN_SHOP) {
            throw new DomainException.TooManyRequests(OrderError.GUEST_BUSY, IP_WINDOW.toSeconds());
        }
        if (store.openUnpaidOfPhone(OrderGuest.phoneKey(draft.order().phone())) >= MAX_UNPAID_PER_PHONE) {
            throw new DomainException.Conflict(OrderError.GUEST_PHONE_LIMIT);
        }
        Placed placed = tx.execute(s -> {
            Order order = checkout.createOrder(asGuest(draft.order()));
            order.placeAsGuest(AppLocale.parseOrDefault(draft.locale()).code());
            if (!order.isPaid()) {
                order.payBefore(now.plus(PAY_WITHIN));
            }
            OrderGuest guest = guests.saveAndFlush(new OrderGuest(order, email, keyHash, ipHash, now));
            mail.queueConfirmation(order, guest);
            store.takeResend(order.getId(), now, now);
            activity.recordAfterCommit(ActivityLog.Entry.of(ActivityLog.SITE, "ORDER_CREATED").order(order.getId())
                    .text("Заказ без входа #" + UuidUtil.toString(order.getId()).substring(0, 8) + " на "
                            + MoneyFormat.uah(order.getTotalMinor()))
                    .detail("totalMinor", order.getTotalMinor()).detail("items", order.getItems().size())
                    .detail("payment", order.getPaymentOptionTitle()).detail("delivery", order.getDeliveryMethod()));
            return placed(order, guest);
        });
        return placed;
    }

    /** No account, no promo code, no gift: those are for customers the shop can recognise. */
    private static CreateOrderCommand asGuest(CreateOrderCommand o) {
        return new CreateOrderCommand(null, null, null, List.copyOf(o.items()), o.customerName(), o.phone(), o.comment(),
                null, o.deliveryMethod(), o.npCityRef(), o.npCityName(), o.npWarehouseRef(), o.npWarehouseName(),
                o.paymentOptionId(), OrderSource.WEB, OrderGifts.CHOICE_NONE, o.np());
    }
}
