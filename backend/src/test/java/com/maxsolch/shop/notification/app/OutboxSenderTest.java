package com.maxsolch.shop.notification.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.notification.domain.Notice;
import com.maxsolch.shop.notification.domain.TelegramGateway;
import com.maxsolch.shop.notification.infra.NotificationProperties;
import com.maxsolch.shop.notification.infra.OutboxStore;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.jobs.Workers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** What becomes of an outbox message: only one that surely did not go out is ever sent again. */
@ExtendWith(MockitoExtension.class)
class OutboxSenderTest {

    static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");

    @Mock OutboxStore store;
    @Mock TelegramGateway bot;
    @Mock Messages messages;
    @Mock ActivityLog activity;

    final NotificationProperties props = new NotificationProperties();
    CustomerBot.Dm words = new CustomerBot.Dm("text", null);
    OutboxSender sender;

    @BeforeEach
    void setUp() throws Exception {
        props.getTelegram().setBotToken("test-token");
        lenient().when(messages.localeOf(anyLong())).thenReturn(Locale.ENGLISH);
        lenient().when(activity.bot(any(), any())).thenAnswer(inv -> ((ActivityLog.BotCall<?, ?>) inv.getArgument(1)).call());
        NoticeWriter writer = new NoticeWriter() {
            @Override
            public boolean writes(String kind) {
                return "KNOWN".equals(kind);
            }

            @Override
            public CustomerBot.Dm write(Notice notice, Locale locale) {
                return words;
            }
        };
        sender = new OutboxSender(store, new CustomerBot(bot, props, messages, activity), List.of(writer),
                Clock.fixed(NOW, ZoneOffset.UTC), new Workers());
        lenient().when(store.claim(anyLong(), any(), any())).thenReturn(true);
    }

    private void waiting(Notice... page) {
        when(store.due(any(), anyInt())).thenReturn(List.of(page)).thenReturn(List.of());
    }

    private static Notice notice(long id, int attempts) {
        return new Notice(id, "KNOWN", 42, "{}", attempts);
    }

    private void telegramFails(Exception how) throws Exception {
        when(bot.execute(any(SendMessage.class))).thenThrow(how);
    }

    @Test
    void aMessageIsSentOnceByWhoeverClaimedIt() throws Exception {
        waiting(notice(1, 0), notice(2, 0));
        when(store.claim(eq(2L), any(), any())).thenReturn(false);

        assertThat(sender.drain()).isEqualTo(1);

        verify(bot).execute(any(SendMessage.class));
        verify(store).finish(1, "SENT", null, NOW);
        verify(store, never()).finish(eq(2L), any(), any(), any());
    }

    @Test
    void newsThatIsOldByNowIsDropped() {
        words = null;
        waiting(notice(1, 0));

        sender.drain();

        verifyNoInteractions(bot);
        verify(store).finish(1, "CANCELLED", null, NOW);
    }

    @Test
    void aLostAnswerIsNeverRepeated() throws Exception {
        waiting(notice(1, 0));
        telegramFails(new TelegramApiException("Unable to execute sendmessage method", new SocketTimeoutException("Read timed out")));

        sender.drain();

        verify(store).finish(eq(1L), eq("UNCERTAIN"), any(), eq(NOW));
        verify(store, never()).later(anyLong(), any(), any());
    }

    @Test
    void aConnectionThatWasNeverMadeIsTriedAgainLaterAndNotForever() throws Exception {
        waiting(notice(1, 2), notice(2, OutboxSender.ATTEMPTS - 1));
        telegramFails(new TelegramApiException("Unable to execute sendmessage method", new ConnectException("refused")));

        sender.drain();

        verify(store).later(eq(1L), eq(NOW.plusSeconds(120)), any());
        verify(store).finish(eq(2L), eq("FAILED"), any(), eq(NOW));
    }

    @Test
    void aBlockedBotIsAFinalNoAndSlowDownStopsTheRun() throws Exception {
        waiting(notice(1, 0), notice(2, 0), notice(3, 0));
        when(bot.execute(any(SendMessage.class)))
                .thenThrow(refusal(403, "Forbidden: bot was blocked by the user"))
                .thenThrow(refusal(429, "Too Many Requests: retry after 7"));

        sender.drain();

        verify(store).finish(eq(1L), eq("FAILED"), contains("blocked"), eq(NOW));
        verify(store).later(eq(2L), any(), any());
        verify(store, never()).claim(eq(3L), any(), any());
    }

    @Test
    void whatACrashedCopyWasSendingIsUncertain() {
        sender.tidy();

        verify(store).abandon(NOW.minus(OutboxSender.ABANDONED));
        verifyNoInteractions(bot);
    }

    @Test
    void anUnknownKindDoesNotStopTheRest() throws Exception {
        waiting(new Notice(1, "FROM_THE_FUTURE", 42, "{}", 0), notice(2, 0));

        sender.drain();

        verify(store).finish(eq(1L), eq("FAILED"), any(), eq(NOW));
        verify(store).finish(2, "SENT", null, NOW);
    }

    private static TelegramApiRequestException refusal(int code, String text) throws Exception {
        String json = "{\"ok\":false,\"error_code\":" + code + ",\"description\":\"" + text + "\""
                + (code == 429 ? ",\"parameters\":{\"retry_after\":7}" : "") + "}";
        ApiResponse<?> answer = new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, ApiResponse.class);
        return new TelegramApiRequestException("Error executing SendMessage query", answer);
    }
}
