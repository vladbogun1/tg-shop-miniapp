package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** What a guest reads about the money of an order with a prepayment: online now and on delivery are never mixed up. */
class GuestPrepaymentNotesTest {

    private final OrderCustomerChannel channel = mock(OrderCustomerChannel.class);
    private final OrderCustomerNotifier notifier;

    GuestPrepaymentNotesTest() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        Messages messages = new Messages(source, null);
        notifier = new OrderCustomerNotifier(new ShopZone("Europe/Kyiv"), messages, mock(SettingsService.class),
                new CustomerRejectReason(messages), channel);
    }

    private static Order guest(long total, long prepayment, long received) {
        Order o = new Order();
        OrderFixtures.set(o, "id", UuidUtil.toBytes(UUID.randomUUID().toString()));
        OrderFixtures.set(o, "guestLocale", "ru");
        OrderFixtures.set(o, "currency", "₴");
        OrderFixtures.set(o, "totalMinor", total);
        OrderFixtures.set(o, "prepaymentMinor", prepayment);
        OrderFixtures.set(o, "receivedMinor", received);
        return o;
    }

    @SuppressWarnings("unchecked")
    private String text() {
        ArgumentCaptor<Function<Locale, CustomerNote>> compose = ArgumentCaptor.forClass(Function.class);
        verify(channel).send(any(), any(), any(), compose.capture());
        return compose.getValue().apply(Locale.of("ru")).text().replace('\u00a0', ' ');
    }

    @Test
    void afterThePrepaymentTheRestIsNamed() {
        notifier.onPaymentReceived(guest(300_000, 10_000, 10_000), 10_000);
        assertThat(text()).contains("Поступило 100").containsPattern("При получении на Новой почте: <b>2.?900");
    }

    @Test
    void afterTheFullPaymentThereIsNoRest() {
        notifier.onPaymentReceived(guest(300_000, 0, 300_000), 300_000);
        assertThat(text()).doesNotContain("При получении");
    }

    @Test
    void changedPayment_namesWhatIsOnlineAndWhatIsOnDelivery() {
        Order o = guest(260_000, 100_000, 10_000);
        OrderFixtures.set(o, "paid", true);
        notifier.notifyCustomerTopUp(o, 90_000, true);
        assertThat(text()).contains("Получено: <b>100").contains("Оплатите онлайн: <b>900")
                .containsPattern("При получении на Новой почте: <b>1.?600").doesNotContain("отменится");
    }

    @Test
    void aPartPaymentAfterThePrepayment_isNotCalledPaidInFull() {
        Order o = guest(260_000, 100_000, 100_000);
        OrderFixtures.set(o, "guestLocale", null);
        notifier.onPaymentReceived(o, 90_000);
        assertThat(text()).contains("Поступило 900").containsPattern("При получении на Новой почте: <b>1.?600")
                .doesNotContain("полностью").doesNotContain("проверим");
    }

    @Test
    void anExchangeAsksOnlineForThePrepaymentOnly() {
        Order o = guest(300_000, 10_000, 0);
        OrderFixtures.set(o, "exchangeOfOrderId", UuidUtil.toBytes(UUID.randomUUID().toString()));
        notifier.notifyCustomerExchange(o, "Мышь");
        assertThat(text()).containsPattern("<b>100[^0-9]").containsPattern("при получении: <b>2.?900");
    }
}
