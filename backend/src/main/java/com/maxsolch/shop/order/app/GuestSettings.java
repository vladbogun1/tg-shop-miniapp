package com.maxsolch.shop.order.app;

import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.settings.app.SettingsContribution;
import com.maxsolch.shop.settings.domain.SettingDefinition;
import com.maxsolch.shop.settings.domain.SettingGroup;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.maxsolch.shop.settings.domain.SettingDefinition.boolSetting;

/** The switch of ordering without signing in. It stops new orders only: the ones placed keep their links and letters. */
@Component
@Order(22)
public class GuestSettings implements SettingsContribution {

    public static final String GUEST_ENABLED = "checkout.guestEnabled";

    private final Mailer mailer;

    public GuestSettings(Mailer mailer) {
        this.mailer = mailer;
    }

    @Override
    public List<SettingGroup> groups() {
        return List.of(new SettingGroup("guest", "Заказ без входа",
                "Покупка на сайте без Telegram: заказ, статусы и чеки приходят на e-mail."));
    }

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(boolSetting(GUEST_ENABLED, "guest",
                "Разрешить заказ без входа",
                "Покупатель без Telegram оформляет заказ на сайте по e-mail. Онлайн-оплата или предоплата за 60 минут, "
                        + "Новая почта до отделения или почтомата, до 5 товаров. Выключение запрещает новые такие заказы, "
                        + "уже оформленные продолжают работать.",
                false).withCheck(this::mailIsSetUp));
    }

    private String mailIsSetUp(String label, String value) {
        if ("true".equals(value) && !mailer.enabled()) {
            throw new DomainException.BadRequest(OrderError.GUEST_NEEDS_MAIL);
        }
        return value;
    }
}
