package com.maxsolch.shop.mail.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Service;

/** «Отправить тестовое письмо»: an admin checks the mailbox before switching on what depends on it. */
@Service
public class TestLetter {

    private final Mailer mailer;
    private final AppProperties props;
    private final AdminAuditService audit;

    public TestLetter(Mailer mailer, AppProperties props, AdminAuditService audit) {
        this.mailer = mailer;
        this.props = props;
        this.audit = audit;
    }

    /**
     * @param to  blank = the shop's own mailbox
     * @param via null = the way letters go first
     */
    public Mailer.Sent send(String to, Relay via) {
        if (!mailer.enabled()) {
            throw new DomainException.Conflict(MailError.NOT_CONFIGURED);
        }
        String address = Letter.address(to == null || to.isBlank() ? mailer.status().from() : to);
        if (address == null) {
            throw new DomainException.BadRequest(MailError.BAD_ADDRESS);
        }
        String site = props.getSite().getBaseUrl();
        Mailer.Sent sent = mailer.check(address, via, content(site));
        audit.record("MAIL_TEST", "SETTINGS", null, sent.ok() ? "Тестовое письмо принято" + way(via)
                : "Тестовое письмо не ушло" + way(via) + ": " + sent.error());
        return sent;
    }

    private static String way(Relay via) {
        return via == null ? "" : " (" + via.title() + ")";
    }

    static LetterLayout.Content content(String site) {
        return new LetterLayout.Content("ru", site, "Проверка почты ChiSetup",
                "✅ <b>Почта магазина работает</b>\nТак выглядят письма покупателям, которые заказали без входа.",
                "Открыть сайт", site, "Это тестовое письмо из админки ChiSetup.");
    }
}
