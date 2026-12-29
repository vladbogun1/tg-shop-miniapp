package com.maxsolch.shop.order.app;

import com.maxsolch.shop.customer.app.Customers;
import com.maxsolch.shop.customer.domain.User;
import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.notification.app.CustomerBot;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderMoney;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.infra.GuestClaimCodeStore;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * An order placed without signing in moves to the customer's account; from then on the bot writes instead of the
 * letters. Whose order it is, is proved by the browser it was placed in or by a code sent to its e-mail. The phone
 * proves nothing: it is the recipient's, often a parent's.
 */
@Service
public class GuestOrderClaims {

    static final int MAX_ATTEMPTS = 5;
    static final int MAX_CODES = 5;
    static final Duration CODES_WINDOW = Duration.ofHours(1);
    static final Duration CODE_LIVES = Duration.ofMinutes(10);
    /** After the right code: time to choose the orders. */
    static final Duration CHOICE_LIVES = Duration.ofMinutes(30);
    private static final Duration KEEP = Duration.ofDays(2);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderGuestRepository guests;
    private final OrderRepository orders;
    private final OrderQueryService views;
    private final GuestClaimCodeStore codes;
    private final GuestLinks links;
    private final Mailer mailer;
    private final OrderOps ops;
    private final OrderOnlinePayments payments;
    private final Customers customers;
    private final CustomerBot bot;
    private final ActivityLog activity;
    private final DomainEvents events;
    private final Messages messages;
    private final Clock clock;
    private final TransactionTemplate tx;

    GuestOrderClaims(OrderGuestRepository guests, OrderRepository orders,
                     OrderQueryService views, GuestClaimCodeStore codes, GuestLinks links, Mailer mailer, OrderOps ops,
                     OrderOnlinePayments payments, Customers customers, CustomerBot bot, ActivityLog activity,
                     DomainEvents events, Messages messages, Clock clock, PlatformTransactionManager txManager) {
        this.guests = guests;
        this.orders = orders;
        this.views = views;
        this.codes = codes;
        this.links = links;
        this.mailer = mailer;
        this.ops = ops;
        this.payments = payments;
        this.customers = customers;
        this.bot = bot;
        this.activity = activity;
        this.events = events;
        this.messages = messages;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Paid as much as it needs online: an unpaid guest order lives by rules of its own (an hour to pay). */
    static boolean canMove(Order order) {
        return order.isGuest() && order.isPaid() && OrderMoney.amountDueMinor(order) == 0;
    }

    /**
     * Sends a code to the address if a guest order has it. The answer never tells whether one has: otherwise anybody
     * could ask who shops here.
     */
    public void sendCode(long userId, String rawEmail) {
        String email = Letter.address(rawEmail);
        if (email == null) {
            throw new DomainException.BadRequest(OrderError.GUEST_EMAIL_INVALID);
        }
        if (!mailer.enabled()) {
            throw new DomainException.Conflict(OrderError.GUEST_CLAIM_UNAVAILABLE);
        }
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        tx.executeWithoutResult(s -> {
            customers.lockForUpdate(userId); // two taps at once are one letter
            Instant now = clock.instant();
            if (codes.sentToUser(userId, now.minus(GuestOrders.LETTER_PAUSE)) > 0) {
                throw new DomainException.TooManyRequests(OrderError.GUEST_LETTER_WAIT, GuestOrders.LETTER_PAUSE.toSeconds());
            }
            Instant window = now.minus(CODES_WINDOW);
            if (codes.sentToUser(userId, window) >= MAX_CODES || codes.sentToEmail(email, window) >= MAX_CODES) {
                throw new DomainException.TooManyRequests(OrderError.GUEST_CODE_LIMIT, CODES_WINDOW.toSeconds());
            }
            codes.deleteOlderThan(now.minus(KEEP));
            codes.add(userId, email, links.hashClaimCode(userId, email, code), now, now.plus(CODE_LIVES));
            if (!ofMailbox(email).isEmpty()) {
                Locale locale = messages.localeOf(userId);
                mailer.queue(UUID.randomUUID().toString(), "CLAIM_CODE", null, email, new LetterLayout.Content(
                        locale.getLanguage(), links.site(), messages.get(locale, "mail.claim.subject"),
                        messages.get(locale, "mail.claim.text", code), null, null, messages.get(locale, "mail.claim.footer")));
            }
        });
    }

    /** The orders of the mailbox for whoever typed the code from it. Not in a transaction: a wrong try must count. */
    public List<GuestOrderToAdd> open(long userId, String code) {
        Instant now = clock.instant();
        GuestClaimCodeStore.Code sent = live(userId, now);
        if (!codes.takeAttempt(sent.id(), MAX_ATTEMPTS)) {
            throw new DomainException.TooManyRequests(OrderError.GUEST_CODE_ATTEMPTS, GuestOrders.LETTER_PAUSE.toSeconds());
        }
        if (!MessageDigest.isEqual(sent.hash(), links.hashClaimCode(userId, sent.email(), code.trim()))) {
            throw new DomainException.BadRequest(OrderError.GUEST_CODE_WRONG);
        }
        codes.confirm(sent.id(), now, now.plus(CHOICE_LIVES));
        List<Order> found = ofMailbox(sent.email());
        List<OrderSummaryDto> shown = views.toSummaries(found);
        List<GuestOrderToAdd> result = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            result.add(new GuestOrderToAdd(shown.get(i), canMove(found.get(i))));
        }
        return result;
    }

    /** Adds the chosen orders of the mailbox confirmed by {@link #open}; one that cannot be added stops no other. */
    public List<GuestOrderAdded> add(long userId, List<String> orderIds) {
        GuestClaimCodeStore.Code sent = live(userId, clock.instant());
        if (!sent.confirmed()) {
            throw new DomainException.Forbidden(OrderError.GUEST_CODE_REQUIRED);
        }
        User customer = reachable(userId);
        List<GuestOrderAdded> result = new ArrayList<>();
        for (String id : orderIds.stream().distinct().toList()) {
            try {
                move(ops.toBytes(id, "orderId"), customer, sent.email());
                result.add(new GuestOrderAdded(id, null));
            } catch (DomainException e) {
                result.add(new GuestOrderAdded(id, messages.text(e)));
            }
        }
        return result;
    }

    /** The button on the order's own page: enough in the browser the order was placed in, a letter's link needs a code. */
    public void addOpened(long userId, GuestOrders.Opened opened) {
        if (!opened.origin()) {
            throw new DomainException.Forbidden(OrderError.GUEST_CODE_REQUIRED);
        }
        move(opened.order().getId(), reachable(userId), opened.guest().getEmail());
    }

    private void move(byte[] orderId, User customer, String email) {
        tx.executeWithoutResult(s -> {
            Order order = ops.lock(orderId);
            long userId = customer.getTelegramUserId();
            OrderGuest guest = guests.findById(orderId).filter(g -> g.getEmail().equals(email))
                    .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_NOT_FOUND));
            if (order.getArchivedAt() != null) {
                throw new DomainException.NotFound(OrderError.ORDER_NOT_FOUND);
            }
            if (!order.isGuest()) {
                if (order.getUserId() != null && order.getUserId() == userId) {
                    return; // the second tap
                }
                throw new DomainException.Conflict(OrderError.GUEST_ORDER_TAKEN);
            }
            if (!canMove(order) || payments.hasPaymentInFlight(orderId)) {
                throw new DomainException.Conflict(OrderError.GUEST_ORDER_UNPAID);
            }
            order.moveToAccount(userId, customer.getUsername());
            orders.save(order);
            mailer.cancel(orderId);
            activity.recordAfterCommit(activity.fromRequest("GUEST_ORDER_ADDED").order(orderId)
                    .text("Покупатель сам добавил заказ #" + UuidUtil.toString(orderId).substring(0, 8)
                            + " в свой аккаунт, письма на " + Letter.mask(guest.getEmail()) + " больше не идут"));
            events.publish(new OrderEvents.Claimed(orderId));
        });
    }

    /** The bot must be able to write: after the move there are no letters. Asks Telegram, so not in a transaction. */
    private User reachable(long userId) {
        User customer = customers.findById(userId)
                .orElseThrow(() -> new DomainException.Unauthorized(OrderError.GUEST_CLAIM_UNAVAILABLE));
        if (bot.isShutOutBy(userId)) {
            throw new DomainException.Conflict(OrderError.GUEST_BOT_CLOSED);
        }
        return customer;
    }

    private GuestClaimCodeStore.Code live(long userId, Instant now) {
        return codes.newest(userId).filter(c -> c.expiresAt().isAfter(now))
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.GUEST_CODE_EXPIRED));
    }

    /** Still a guest's, newest first; without the ones that were never paid and are cancelled. */
    private List<Order> ofMailbox(String email) {
        List<byte[]> ids = guests.findByEmail(email).stream().map(OrderGuest::getOrderId).toList();
        return orders.findAllById(ids).stream()
                .filter(o -> o.isGuest() && o.getArchivedAt() == null
                        && (o.isPaid() || o.getStatus() != OrderStatus.REJECTED))
                .sorted(Comparator.comparing(Order::getCreatedAt).reversed()).toList();
    }
}
