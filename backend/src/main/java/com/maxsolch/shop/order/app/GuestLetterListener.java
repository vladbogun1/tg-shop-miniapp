package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.tx.BeforeCommit;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;

/**
 * A guest has nothing but the letters, so the letter is saved into the mail queue together with the change it is about:
 * a restart between the commit and the notification loses nothing. Nothing is sent from here (the mail job does it).
 * A letter that cannot be written is logged and does not undo the change.
 */
@Slf4j
@Component
public class GuestLetterListener {

    private final GuestMail mail;
    private final OrderRepository orders;
    private final CustomerNews news;
    private final GuestHeldLetters held;

    GuestLetterListener(GuestMail mail, OrderRepository orders, CustomerNews news, GuestHeldLetters held) {
        this.mail = mail;
        this.orders = orders;
        this.news = news;
        this.held = held;
    }

    @BeforeCommit
    public void on(OrderEvents.ForCustomer event) {
        try {
            if (mail.canReach(event.orderId())) {
                orders.findWithItemsById(event.orderId()).ifPresent(order -> {
                    if (!held.take(order, event)) {
                        news.tell(order, event);
                    }
                });
            }
        } catch (ConcurrencyFailureException e) {
            throw e; // the database may have undone the whole transaction: the publisher must not go on as if saved
        } catch (RuntimeException e) {
            log.warn("Letter about {} of order {} failed: {}", event.getClass().getSimpleName(),
                    UuidUtil.toString(event.orderId()), e.getMessage(), e);
        }
    }
}
