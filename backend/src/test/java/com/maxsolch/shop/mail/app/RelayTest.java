package com.maxsolch.shop.mail.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.QueuedLetter;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender;
import com.maxsolch.shop.mail.domain.RelaySender.Problem;
import com.maxsolch.shop.mail.infra.MailOutboxStore;
import com.maxsolch.shop.mail.infra.MailProperties;
import com.maxsolch.shop.mail.infra.ResendClient;
import com.maxsolch.shop.mail.infra.RelayStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.HttpClientsProperties;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.settings.app.SettingsService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Resend first, the mailbox for what it refuses; against a tiny HTTP server in place of Resend. */
class RelayTest {

    private static final Mailbox SHOP = new Mailbox("shop@gmail.com", "app-password");
    private static final Letter LETTER = new Letter("a@b.com", "Тема", "<b>Привіт</b>", "Привіт");
    private static final SmtpClient.Result FROM_MAILBOX = new SmtpClient.Result(true, false, null);

    private final ObjectMapper json = new ObjectMapper();
    private final RelayStore store = mock(RelayStore.class);
    private final SmtpClient smtp = mock(SmtpClient.class);
    private final MailAccount mailbox = mock(MailAccount.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final List<String> keys = new ArrayList<>();
    private final List<JsonNode> bodies = new ArrayList<>();
    private final SettingsService settings = mock(SettingsService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<SettingsService> provided = mock(ObjectProvider.class);
    private final Map<String, String> remembered = new HashMap<>();
    private Clock clock = Clock.fixed(Instant.parse("2026-12-29T21:30:00Z"), ZoneOffset.UTC);
    /** What Resend says in {@code x-resend-daily-quota}, null = nothing. */
    private String usedToday;
    private String authorization;
    private int status = 200;
    private String answer = "{\"id\":\"1\"}";
    /** Resend takes the letter, the connection breaks before the answer, and nobody listens after that. */
    private boolean breaks;
    private HttpServer server;
    private ResendClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/emails", x -> {
            authorization = x.getRequestHeaders().getFirst("Authorization");
            keys.add(x.getRequestHeaders().getFirst("Idempotency-Key"));
            bodies.add(json.readTree(x.getRequestBody()));
            if (breaks) {
                Thread.ofVirtual().start(() -> server.stop(0));
                x.close();
                return;
            }
            byte[] out = answer.getBytes(StandardCharsets.UTF_8);
            if (usedToday != null) {
                x.getResponseHeaders().add("x-resend-daily-quota", usedToday);
            }
            x.sendResponseHeaders(status, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        server.start();
        MailProperties props = new MailProperties();
        props.setResendUrl("http://127.0.0.1:" + server.getAddress().getPort());
        client = new ResendClient(props, json, new HttpClients(new HttpClientsProperties()));
        when(mailbox.current()).thenReturn(Optional.of(SHOP));
        when(store.find(any())).thenReturn(Optional.empty());
        when(smtp.send(any(), any(), any())).thenReturn(FROM_MAILBOX);
        when(provided.getObject()).thenReturn(settings);
        when(settings.system(any())).thenAnswer(i -> Optional.ofNullable(remembered.get(i.<String>getArgument(0))));
        doAnswer(i -> remembered.put(i.getArgument(0), i.getArgument(1))).when(settings).putSystem(any(), any());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private RelayAccounts account(int jwtFill) {
        byte[] secret = new byte[48];
        java.util.Arrays.fill(secret, (byte) jwtFill);
        AppProperties props = new AppProperties();
        props.getSecurity().setJwtSecret(Base64.getEncoder().encodeToString(secret));
        props.getSite().setBaseUrl("https://shop.test");
        return new RelayAccounts(store, List.of(client), mailbox, props, audit, mock(CurrentActor.class),
                new RelayUsage(provided, clock), clock);
    }

    /** Connects through the real code, so the stored key is a sealed one. */
    private MailRoute connected() {
        RelayAccounts account = account(1);
        account.connect(Relay.RESEND, " Orders@Mail.Shop.test ", " re_secret ");
        ArgumentCaptor<String> sealed = ArgumentCaptor.forClass(String.class);
        verify(store).save(eq(Relay.RESEND), eq("orders@mail.shop.test"), sealed.capture(), anyLong(), any());
        assertThat(sealed.getValue()).startsWith("v1:").doesNotContain("re_secret");
        when(store.find(any())).thenReturn(Optional.of(
                new RelayStore.Row("orders@mail.shop.test", sealed.getValue(), null, null, null)));
        keys.clear();
        bodies.clear();
        return new MailRoute(account, smtp);
    }

    private void answers(int code, String name) {
        status = code;
        answer = "{\"statusCode\":" + code + ",\"name\":\"" + name + "\",\"message\":\"no\"}";
    }

    @Test
    void theLetterGoesThroughResendWithTheReceipt() {
        MailRoute route = connected();
        assertThat(route.send(SHOP, "now", LETTER, new Letter.Attachment("чек.pdf", "application/pdf", new byte[]{1, 2, 3}), false).ok()).isTrue();

        JsonNode body = bodies.getFirst();
        assertThat(authorization).isEqualTo("Bearer re_secret");
        assertThat(body.path("from").asText()).isEqualTo("ChiSetup <orders@mail.shop.test>");
        assertThat(body.path("reply_to").asText()).isEqualTo("shop@gmail.com");
        assertThat(body.path("to").get(0).asText()).isEqualTo("a@b.com");
        assertThat(body.path("html").asText()).isEqualTo("<b>Привіт</b>");
        assertThat(body.path("text").asText()).isEqualTo("Привіт");
        assertThat(body.path("attachments").get(0).path("filename").asText()).isEqualTo("чек.pdf");
        assertThat(body.path("attachments").get(0).path("content").asText()).isEqualTo("AQID");
        verify(smtp, never()).send(any(), any(), any());
        verify(store).works(Relay.RESEND);
    }

    @ParameterizedTest
    @CsvSource({"429,daily_quota_exceeded,QUOTA", "429,monthly_quota_exceeded,QUOTA", "401,validation_error,KEY",
            "403,suspended_api_key,KEY", "403,validation_error,DOMAIN", "422,validation_error,OTHER"})
    void whatResendRefusesGoesFromTheMailboxAtOnce(int code, String name, Problem problem) {
        MailRoute route = connected();
        answers(code, name);
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true)).isEqualTo(FROM_MAILBOX);
        verify(smtp).send(SHOP, LETTER, null);
        verify(store).problem(eq(Relay.RESEND), eq(problem), contains(name), any());
    }

    @ParameterizedTest
    @CsvSource({"500,application_error", "503,service_unavailable", "429,rate_limit_exceeded", "409,concurrent_idempotent_requests"})
    void anUnclearAnswerIsAskedAgainWithTheSameKeyAndOnlyThenTheMailbox(int code, String name) {
        MailRoute route = connected();
        answers(code, name);
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isFalse();
        assertThat(keys).as("one repeat inside the call").hasSize(2);
        verify(smtp, never()).send(any(), any(), any());

        assertThat(route.send(SHOP, "queue:1", LETTER, null, false)).isEqualTo(FROM_MAILBOX);
        assertThat(keys).hasSize(4).containsOnly(keys.getFirst());
        verify(smtp).send(SHOP, LETTER, null);
    }

    @Test
    void anotherEventIsAnotherLetter() {
        MailRoute route = connected();
        route.send(SHOP, "queue:1", LETTER, null, true);
        route.send(SHOP, "queue:2", LETTER, null, true);
        assertThat(keys).doesNotHaveDuplicates().hasSize(2);
    }

    @Test
    void unreachableResendDoesNotHoldTheLetter() {
        MailRoute route = connected();
        server.stop(0);
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true)).isEqualTo(FROM_MAILBOX);
    }

    @Test
    void aBreakAfterResendGotTheLetterIsNotARefusal() {
        MailRoute route = connected();
        breaks = true;
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isFalse();
        assertThat(keys).hasSize(1);
        verify(smtp, never()).send(any(), any(), any());
    }

    @Test
    void theQueueAsksResendTwiceAndThenSendsFromTheMailbox() {
        MailRoute route = connected();
        answers(500, "application_error");
        MailOutboxStore outbox = mock(MailOutboxStore.class);
        when(outbox.claim(any(), any(), any())).thenReturn(true);
        MailJobs jobs = new MailJobs(outbox, route, mailbox, mock(ActivityLog.class), Clock.systemUTC());

        when(outbox.due(any(), anyInt())).thenReturn(List.of(new QueuedLetter(7, "TEST", null, LETTER, 0)));
        jobs.send();
        verify(outbox).retry(eq(7L), contains("500"), any());
        verify(smtp, never()).send(any(), any(), any());

        when(outbox.due(any(), anyInt())).thenReturn(List.of(new QueuedLetter(7, "TEST", null, LETTER, 1)));
        jobs.send();
        verify(outbox).sent(eq(7L), any());
        verify(smtp).send(SHOP, LETTER, null);
        assertThat(keys).containsOnly(keys.getFirst());
    }

    @Test
    void theTestLetterDoesNotHideAProblemBehindTheMailbox() {
        MailRoute route = connected();
        answers(401, "validation_error");
        assertThat(route.check(SHOP, null, LETTER).ok()).isFalse();
        verify(smtp, never()).send(any(), any(), any());
    }

    @Test
    void theCheckLetterGoesToTheMailboxAndARefusedKeyIsNotSaved() {
        RelayAccounts account = account(1);
        answers(401, "validation_error");
        assertThatThrownBy(() -> account.connect(Relay.RESEND, "orders@mail.shop.test", "re_bad")).isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(MailError.RELAY_KEY_REFUSED);
        assertThat(bodies.getFirst().path("to").get(0).asText()).isEqualTo("shop@gmail.com");
        answers(403, "validation_error");
        assertThatThrownBy(() -> account.connect(Relay.RESEND, "orders@mail.shop.test", "re_ok"))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(MailError.RELAY_DOMAIN);
        answers(422, "validation_error");
        assertThatThrownBy(() -> account.connect(Relay.RESEND, "orders@mail.shop.test", "re_ok"))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(MailError.RELAY_REFUSED);
        assertThatThrownBy(() -> account.connect(Relay.RESEND, "orders@mail.shop.test", "ключ"))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(MailError.RELAY_KEY_REQUIRED);
        verify(store, never()).save(any(), any(), any(), anyLong(), any());
    }

    @Test
    void onAnotherServerTheKeyDoesNotOpenAndLettersGoFromTheMailbox() {
        connected();
        RelayAccounts copy = account(2);
        assertThat(copy.views().getFirst().broken()).isTrue();
        assertThat(new MailRoute(copy, smtp).send(SHOP, "queue:1", LETTER, null, true)).isEqualTo(FROM_MAILBOX);
        verify(smtp).send(SHOP, LETTER, null);
        assertThat(new MailRoute(copy, smtp).check(SHOP, null, LETTER).ok()).as("the test letter tells it").isFalse();
        verify(smtp).send(SHOP, LETTER, null);
        assertThat(bodies).isEmpty();
    }

    /** The free plan: 100 letters a day, a new day at midnight UTC. The number is Resend's, not ours. */
    @Test
    void theSettingsShowHowMuchOfTheDaysLimitIsUsedUp() {
        usedToday = "1";
        MailRoute route = connected();
        assertThat(account(1).views().getFirst().usage()).isEqualTo(new RelayUsage.UsedToday(1, 100));

        usedToday = "64";
        route.send(SHOP, "queue:1", LETTER, null, true);
        assertThat(account(1).views().getFirst().usage()).isEqualTo(new RelayUsage.UsedToday(64, 100));

        usedToday = null; // a refusal that does not name the number changes nothing
        answers(422, "validation_error");
        route.send(SHOP, "queue:2", LETTER, null, true);
        assertThat(account(1).views().getFirst().usage().used()).isEqualTo(64);

        clock = Clock.offset(clock, Duration.ofHours(3));
        assertThat(account(1).views().getFirst().usage()).as("the next day in UTC").isEqualTo(new RelayUsage.UsedToday(0, 100));
    }

    @ParameterizedTest
    @CsvSource(value = {"null", "''", "many", "64/100", "-1"}, nullValues = "null")
    void aLetterTakenWithoutANumberMeansThereIsNoDailyLimitToShow(String header) {
        usedToday = "64";
        MailRoute route = connected();
        usedToday = header;
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isTrue();
        assertThat(account(1).views().getFirst().usage()).isNull();
    }

    @Test
    void theKeyIsNotPrinted() {
        assertThat(new RelaySender("a@b.co", "re_secret").toString()).doesNotContain("re_secret");
    }
}
