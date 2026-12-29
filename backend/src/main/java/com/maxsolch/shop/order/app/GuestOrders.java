package com.maxsolch.shop.order.app;

import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.order.domain.OrderMessage;
import com.maxsolch.shop.order.infra.GuestOrderStore;
import com.maxsolch.shop.order.infra.OrderGuestRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Who may see a guest order and where its letters go. Every {@code /api/guest/orders/{id}} endpoint goes through
 * {@link #open} first; an order of a signed-in customer is never opened here, whatever the cookie says.
 */
@Service
public class GuestOrders {

    static final int MAX_ATTEMPTS = 5;
    static final Duration ATTEMPTS_WINDOW = Duration.ofMinutes(15);
    static final Duration LETTER_PAUSE = Duration.ofSeconds(60);

    /** @param origin the browser the order was placed in */
    public record Opened(Order order, OrderGuest guest, boolean origin) {
    }

    private final OrderRepository orders;
    private final OrderGuestRepository guests;
    private final GuestOrderStore store;
    private final GuestLinks links;
    private final GuestMail mail;
    private final Mailer mailer;
    private final GuestHeldLetters held;
    private final OrderOps ops;
    private final OrderOnlinePayments payments;
    private final Clock clock;

    GuestOrders(OrderRepository orders, OrderGuestRepository guests, GuestOrderStore store, GuestLinks links,
                GuestMail mail, Mailer mailer, GuestHeldLetters held, OrderOps ops, OrderOnlinePayments payments,
                Clock clock) {
        this.orders = orders;
        this.guests = guests;
        this.store = store;
        this.links = links;
        this.mail = mail;
        this.mailer = mailer;
        this.held = held;
        this.ops = ops;
        this.payments = payments;
        this.clock = clock;
    }

    /** The order of the URL for the holder of its session; the same refusal whether the order exists or not. */
    public Opened open(String id, String session) {
        OrderGuest guest = guest(id, OrderError.GUEST_SESSION_REQUIRED);
        GuestLinks.Session s = links.read(guest, session);
        if (s == null) {
            throw new DomainException.Forbidden(OrderError.GUEST_SESSION_REQUIRED);
        }
        return new Opened(guestOrder(guest), guest, s.origin());
    }

    /**
     * The link of a letter opened in another browser: the token and the end of the phone number together.
     *
     * @return the value of the session cookie
     */
    public String enter(String id, String token, String phoneEnd) {
        OrderGuest guest = guest(id, OrderError.GUEST_LINK_INVALID);
        if (!links.opens(guest, token)) {
            throw new DomainException.Forbidden(OrderError.GUEST_LINK_INVALID);
        }
        Order order = guestOrder(guest);
        Instant now = clock.instant();
        if (!store.takeAttempt(guest.getOrderId(), MAX_ATTEMPTS, now.minus(ATTEMPTS_WINDOW), now)) {
            throw new DomainException.TooManyRequests(OrderError.GUEST_ATTEMPTS, ATTEMPTS_WINDOW.toSeconds());
        }
        if (!OrderGuest.knowsPhone(order, phoneEnd)) {
            throw new DomainException.BadRequest(OrderError.GUEST_PHONE_WRONG);
        }
        store.forgetAttempts(guest.getOrderId());
        return links.session(guest, false);
    }

    public GuestContactDto contact(Opened o) {
        String email = o.origin() ? o.guest().getEmail() : Letter.mask(o.guest().getEmail());
        return contact(o.guest(), email, o.origin() && correctable(o.order()),
                GuestOrderMove.allowed(o.order()) ? (o.origin() ? "HERE" : "CODE") : null);
    }

    /**
     * The customer mistyped the address: only from the browser the order was placed in and only until it is paid
     * (later the address is a proof of the purchase, and the admin changes it). The old letters stop working.
     *
     * @return the new value of the session cookie
     */
    @Transactional
    public String correctEmail(Opened o, String email) {
        Order order = ops.lock(o.order().getId());
        if (!o.origin() || !correctable(order) || payments.hasPaymentInFlight(order.getId())) {
            throw new DomainException.Conflict(OrderError.GUEST_EMAIL_LOCKED);
        }
        takeLetter(order);
        return links.session(changeEmail(order, email), true);
    }

    @Transactional
    public void sendLinkAgain(Opened o) {
        takeLetter(o.order());
        mail.queueConfirmation(orders.findWithItemsById(o.order().getId()).orElseThrow(), o.guest());
    }

    /** The replacement parcel of an exchange belongs to the same guest and has a link of its own. */
    @Transactional
    public void copyContact(Order from, Order to) {
        if (from.isGuest()) {
            OrderGuest guest = guests.findById(from.getId()).orElseThrow();
            to.placeAsGuest(from.getGuestLocale());
            guests.save(new OrderGuest(to, guest.getEmail(), null, null, clock.instant()));
        }
    }

    // ------------------------------------------------------------------ for the admin (see AdminGuestOrder)

    GuestContactDto contactForAdmin(byte[] orderId) {
        OrderGuest guest = required(orderId);
        return contact(guest, guest.getEmail(), true, null);
    }

    /** Another address and a new link; the letters still waiting for the old one are dropped. */
    OrderGuest changeEmail(Order order, String email) {
        String address = Letter.address(email);
        if (address == null) {
            throw new DomainException.BadRequest(OrderError.GUEST_EMAIL_INVALID);
        }
        OrderGuest guest = required(order.getId());
        guest.changeEmail(address);
        return sendNewLink(order, guest);
    }

    /** Closes every link and session of the order and sends a new link to the same address. */
    OrderGuest closeLinks(Order order) {
        OrderGuest guest = required(order.getId());
        guest.closeLinks();
        return sendNewLink(order, guest);
    }

    private OrderGuest sendNewLink(Order order, OrderGuest guest) {
        OrderGuest saved = guests.saveAndFlush(guest);
        List<OrderMessage> answers = held.takeAnswers(order.getId());
        mailer.cancel(order.getId());
        mail.queueConfirmation(order, saved);
        held.queue(order, answers);
        return saved;
    }

    OrderGuest required(byte[] orderId) {
        return guests.findById(orderId).filter(g -> orders.findById(orderId).filter(Order::isGuest).isPresent())
                .orElseThrow(() -> new DomainException.BadRequest(OrderError.GUEST_NOT_A_GUEST));
    }

    private void takeLetter(Order order) {
        Instant now = clock.instant();
        if (!store.takeResend(order.getId(), now.minus(LETTER_PAUSE), now)) {
            throw new DomainException.TooManyRequests(OrderError.GUEST_LETTER_WAIT, LETTER_PAUSE.toSeconds());
        }
    }

    private GuestContactDto contact(OrderGuest guest, String email, boolean canChange, String addToAccount) {
        Mailer.LetterState letter = mailer.latest(guest.getOrderId()).orElse(null);
        return new GuestContactDto(email, canChange, letter == null ? null : letter.status(),
                letter == null ? null : letter.at(), addToAccount);
    }

    private static boolean correctable(Order order) {
        return !order.isPaid() && order.getReceivedMinor() <= 0;
    }

    private OrderGuest guest(String id, OrderError refusal) {
        try {
            return guests.findById(UuidUtil.toBytes(id)).orElseThrow(() -> new DomainException.Forbidden(refusal));
        } catch (IllegalArgumentException e) {
            throw new DomainException.Forbidden(refusal);
        }
    }

    /** After the cookie or the link was checked: only its holder learns that the order has moved to an account. */
    private Order guestOrder(OrderGuest guest) {
        Order order = orders.findById(guest.getOrderId()).filter(o -> o.getArchivedAt() == null)
                .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_NOT_FOUND));
        if (!order.isGuest()) {
            throw new DomainException.Conflict(OrderError.GUEST_ORDER_LINKED);
        }
        return order;
    }
}
