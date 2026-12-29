package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.notification.app.OutboxSender;
import com.maxsolch.shop.notification.domain.TelegramGateway;
import com.maxsolch.shop.notification.infra.TelegramBotConfig;
import com.maxsolch.shop.preorder.infra.PreorderProperties;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** The message about goods that came: written with the receipt, sent after it, once. */
@TestPropertySource(properties = {"app.telegram.bot-token=123456:IT-FAKE-TOKEN", "app.telegram.bot-username=it_bot"})
class SupplyNoticesIT extends AbstractSupplyReceivingIT {

    @MockitoBean
    private TelegramGateway telegram;
    @MockitoBean
    private TelegramBotConfig polling;
    @Autowired
    private OutboxSender sender;
    @Autowired
    private PreorderProperties delay;
    @Autowired
    private SupplyTakingBack takingBack;

    private Product mouse;
    private long user;
    private SupplyView v;
    private long box;

    @BeforeEach
    void twoMiceAndOnePerson() {
        jdbc.update("DELETE FROM notification_outbox");
        mouse = shown(190_000);
        user = waiting(mouse);
        v = expected(new Bought(id(mouse), 2, "400.00"));
        box = open(v);
        count(v, box, id(mouse), 2, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
    }

    private static SendMessage to(long user) {
        return argThat((SendMessage m) -> m != null && String.valueOf(user).equals(m.getChatId()));
    }

    private List<String> outbox() {
        return jdbc.queryForList("SELECT CONCAT(kind, ':', state) FROM notification_outbox WHERE recipient_id = ? ORDER BY id", String.class, user);
    }

    @Test
    void onePersonGetsOneHoldAndOneMessageHoweverOftenTheReceiptIsRepeated() throws Exception {
        UUID once = key();
        long version = version(v);
        String token = receiving.compare(id(v), box, true).token();
        SupplyMutation done = receiving.post(id(v), box, once, version, token, true);
        assertThat(receiving.post(id(v), box, once, version, token, true)).isEqualTo(done);
        sender.drain();

        assertThat(placeOf(user)).isEqualTo("HELD:1");
        assertThat(outbox()).containsExactly("PREORDER_HOLD:SENT");
        verify(telegram, times(1)).execute(to(user));
    }

    @Test
    void aReceiptThatFailsTellsNobody() throws Exception {
        assertThat(catchThrowable(() -> receiving.post(id(v), box, key(), version(v), "stale", true))).isNotNull();

        assertThat(outbox()).isEmpty();
        verify(telegram, never()).execute(to(user));
    }

    @Test
    void aLostAnswerDoesNotUndoTheReceiptAndIsNotRepeated() throws Exception {
        doThrow(new TelegramApiException("no answer", new SocketTimeoutException("Read timed out"))).when(telegram).execute(any(SendMessage.class));
        post(v, box, true);
        sender.drain();

        assertThat(stockOf(mouse)).isEqualTo(2);
        assertThat(outbox()).containsExactly("PREORDER_HOLD:UNCERTAIN");
        verify(telegram, times(1)).execute(to(user));
    }

    /** Ten seconds pass between the receipt and the message: whoever pressed by mistake takes the box back before that. */
    @Test
    void aBoxTakenBackBeforeTheMessageWentTellsNobody() throws Exception {
        delay.getPreorder().setNoticeDelay(Duration.ofSeconds(10));
        try {
            post(v, box, true);
        } finally {
            delay.getPreorder().setNoticeDelay(Duration.ZERO);
        }
        sender.drain();
        assertThat(outbox()).containsExactly("PREORDER_HOLD:PENDING");

        takingBack.box(id(v), box, key(), version(v), "Не та коробка");
        assertThat(outbox()).containsExactly("PREORDER_HOLD:CANCELLED");
        assertThat(placeOf(user)).isEqualTo("WAITING:0");
        assertThat(stockOf(mouse)).isZero();
        verify(telegram, never()).execute(to(user));

        assertThat(said(v, open(v), id(mouse))).isEqualTo("2;;0;;");          // the same box again: nobody counts it from the start
    }

    @Test
    void aBoxIsNotTakenBackFromUnderAPersonWhoWasTold() throws Exception {
        post(v, box, true);
        sender.drain();

        refused(SupplyError.HOLD_CONFLICT, () -> takingBack.box(id(v), box, key(), version(v), "Не та коробка"));
        assertThat(placeOf(user)).isEqualTo("HELD:1");
    }

    @Test
    void withoutAConnectionTheMessageWaitsAndOldNewsIsDropped() throws Exception {
        doThrow(new TelegramApiException("no way", new ConnectException("refused"))).when(telegram).execute(any(SendMessage.class));
        post(v, box, true);
        assertThat(outbox()).containsExactly("PREORDER_HOLD:PENDING");
        verify(telegram, times(1)).execute(to(user));

        // the person bought it meanwhile
        jdbc.update("UPDATE preorder_subscriptions SET status = 'BOUGHT', held_qty = 0, hold_until = NULL WHERE user_id = ?", user);
        jdbc.update("UPDATE notification_outbox SET available_at = created_at WHERE recipient_id = ?", user);
        sender.drain();

        assertThat(outbox()).containsExactly("PREORDER_HOLD:CANCELLED");
        verify(telegram, times(1)).execute(to(user));
    }
}
