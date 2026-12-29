package com.maxsolch.shop.order.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.order.domain.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What an admin does about the e-mail of a guest order: a customer who mistyped it or lost the letter calls the shop. */
@Service
public class AdminGuestOrder {

    private final GuestOrders guests;
    private final GuestMail mail;
    private final OrderOps ops;
    private final AdminAuditService audit;

    AdminGuestOrder(GuestOrders guests, GuestMail mail, OrderOps ops, AdminAuditService audit) {
        this.guests = guests;
        this.mail = mail;
        this.ops = ops;
        this.audit = audit;
    }

    public GuestContactDto contact(String id) {
        return guests.contactForAdmin(ops.toBytes(id, "orderId"));
    }

    @Transactional
    public GuestContactDto changeEmail(String id, String email) {
        Order order = ops.lock(ops.toBytes(id, "orderId"));
        String address = guests.changeEmail(order, email).getEmail();
        audit.record("ORDER_GUEST_EMAIL", "ORDER", id, "почта покупателя изменена на " + Letter.mask(address)
                + ", старая ссылка закрыта");
        return guests.contactForAdmin(order.getId());
    }

    /** @param close the old link leaked: stop it and send a new one */
    @Transactional
    public GuestContactDto sendLink(String id, boolean close) {
        Order order = ops.lock(ops.toBytes(id, "orderId"));
        if (close) {
            guests.closeLinks(order);
        } else {
            mail.queueConfirmation(order, guests.required(order.getId()));
        }
        audit.record("ORDER_GUEST_LINK", "ORDER", id, close ? "старая ссылка на заказ закрыта, отправлена новая"
                : "ссылка на заказ отправлена ещё раз");
        return guests.contactForAdmin(order.getId());
    }
}
