package com.maxsolch.shop.mail.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.MailError;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender.Problem;
import com.maxsolch.shop.mail.infra.BrevoClient;
import com.maxsolch.shop.mail.infra.MailProperties;
import com.maxsolch.shop.mail.infra.RelayStore;
import com.maxsolch.shop.mail.infra.ResendClient;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.HttpClientsProperties;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.settings.app.SettingsService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Resend, then Brevo, then the mailbox; against a tiny HTTP server in place of both services. */
class BrevoTest {

    private static final Mailbox SHOP = new Mailbox("shop@gmail.com", "app-password");
    private static final Letter LETTER = new Letter("a@b.com", "Тема", "<b>Привіт</b>", "Привіт");
    private static final SmtpClient.Result FROM_MAILBOX = new SmtpClient.Result(true, false, null);

    private final ObjectMapper json = new ObjectMapper();
    private final RelayStore store = mock(RelayStore.class);
    private final Map<Relay, RelayStore.Row> rows = new EnumMap<>(Relay.class);
    private final SmtpClient smtp = mock(SmtpClient.class);
    private final Map<String, String> settings = new HashMap<>();
    private Clock clock = Clock.fixed(Instant.parse("2026-12-29T21:30:00Z"), ZoneOffset.UTC);

    private final List<JsonNode> toBrevo = new ArrayList<>();
    private final List<String> askedDomains = new ArrayList<>();
    private String apiKey;
    private int toResend;
    private int resendStatus = 200;
    private String resendAnswer = "{\"id\":\"1\"}";
    private int status = 201;
    private String answer = "{\"messageId\":\"1\"}";
    private int domainStatus = 200;
    private String domainAnswer = "{\"domain\":\"mail.shop.test\",\"verified\":true,\"authenticated\":true}";
    private HttpServer server;
    private RelayAccounts accounts;
    private MailRoute route;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/emails", x -> {
            toResend++;
            reply(x, resendStatus, resendAnswer);
        });
        server.createContext("/smtp/email", x -> {
            apiKey = x.getRequestHeaders().getFirst("api-key");
            toBrevo.add(json.readTree(x.getRequestBody()));
            reply(x, status, answer);
        });
        server.createContext("/senders/domains/", x -> {
            askedDomains.add(x.getRequestURI().getPath());
            reply(x, domainStatus, domainAnswer);
        });
        server.start();

        when(store.find(any())).thenAnswer(i -> Optional.ofNullable(rows.get(i.<Relay>getArgument(0))));
        doAnswer(i -> rows.put(i.getArgument(0), new RelayStore.Row(i.getArgument(1), i.getArgument(2), null, null, null)))
                .when(store).save(any(), any(), any(), anyLong(), any());
        when(smtp.send(any(), any(), any())).thenReturn(FROM_MAILBOX);
        accounts = accounts();
        route = new MailRoute(accounts, smtp);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void reply(HttpExchange x, int status, String body) throws IOException {
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(status, out.length);
        x.getResponseBody().write(out);
        x.close();
    }

    @SuppressWarnings("unchecked")
    private RelayAccounts accounts() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        MailProperties mail = new MailProperties();
        mail.setResendUrl(url);
        mail.setBrevoUrl(url);
        HttpClients http = new HttpClients(new HttpClientsProperties());
        AppProperties props = new AppProperties();
        props.getSecurity().setJwtSecret(Base64.getEncoder().encodeToString(new byte[48]));
        props.getSite().setBaseUrl("https://shop.test");
        MailAccount mailbox = mock(MailAccount.class);
        when(mailbox.current()).thenReturn(Optional.of(SHOP));
        SettingsService service = mock(SettingsService.class);
        when(service.system(any())).thenAnswer(i -> Optional.ofNullable(settings.get(i.<String>getArgument(0))));
        doAnswer(i -> settings.put(i.getArgument(0), i.getArgument(1))).when(service).putSystem(any(), any());
        ObjectProvider<SettingsService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(service);
        return new RelayAccounts(store, List.of(new BrevoClient(mail, json, http), new ResendClient(mail, json, http)), mailbox,
                props, mock(AdminAuditService.class), mock(CurrentActor.class), new RelayUsage(provider, clock), clock);
    }

    private void connectBoth() {
        accounts.connect(Relay.RESEND, "orders@shop.test", "re_secret");
        accounts.connect(Relay.BREVO, "orders@mail.shop.test", "xkeysib-secret");
        toBrevo.clear();
        toResend = 0;
    }

    private void resendIsSpent() {
        resendStatus = 429;
        resendAnswer = "{\"name\":\"daily_quota_exceeded\",\"message\":\"no\"}";
    }

    private void brevoSays(int code, String name, String message) {
        status = code;
        answer = "{\"code\":\"" + name + "\",\"message\":\"" + message + "\"}";
    }

    @Test
    void whileResendTakesLettersBrevoIsNotAsked() {
        connectBoth();
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isTrue();
        assertThat(toResend).isEqualTo(1);
        assertThat(toBrevo).isEmpty();
    }

    @Test
    void whatResendRefusesGoesThroughBrevoWithTheReceipt() {
        connectBoth();
        resendIsSpent();
        assertThat(route.send(SHOP, "now", LETTER, new Letter.Attachment("чек.pdf", "application/pdf", new byte[]{1, 2, 3}), false).ok()).isTrue();

        JsonNode body = toBrevo.getFirst();
        assertThat(apiKey).isEqualTo("xkeysib-secret");
        assertThat(body.path("sender").path("email").asText()).isEqualTo("orders@mail.shop.test");
        assertThat(body.path("sender").path("name").asText()).isEqualTo("ChiSetup");
        assertThat(body.path("replyTo").path("email").asText()).isEqualTo("shop@gmail.com");
        assertThat(body.path("to").get(0).path("email").asText()).isEqualTo("a@b.com");
        assertThat(body.path("subject").asText()).isEqualTo("Тема");
        assertThat(body.path("htmlContent").asText()).isEqualTo("<b>Привіт</b>");
        assertThat(body.path("textContent").asText()).isEqualTo("Привіт");
        assertThat(body.path("attachment").get(0).path("name").asText()).isEqualTo("чек.pdf");
        assertThat(body.path("attachment").get(0).path("content").asText()).isEqualTo("AQID");
        UUID key = UUID.fromString(body.path("headers").path("idempotencyKey").asText());
        assertThat(key.version()).isEqualTo(4);
        assertThat(key.variant()).isEqualTo(2);
        verify(smtp, never()).send(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"402,not_enough_credits,no,QUOTA", "401,unauthorized,Key not found,KEY", "403,permission_denied,not yet activated,OTHER",
            "402,account_under_validation,wait,OTHER", "400,invalid_parameter,Sender is not valid,DOMAIN", "400,invalid_parameter,no,OTHER"})
    void whatBothRefuseGoesFromTheMailboxAtOnce(int code, String name, String message, Problem problem) {
        connectBoth();
        resendIsSpent();
        brevoSays(code, name, message);
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true)).isEqualTo(FROM_MAILBOX);
        assertThat(toBrevo).hasSize(1);
        verify(smtp).send(SHOP, LETTER, null);
        verify(store).problem(eq(Relay.BREVO), eq(problem), contains(name), any());
    }

    @ParameterizedTest
    @CsvSource({"500", "503", "429"})
    void anUnclearAnswerOfBrevoIsAskedAgainWithTheSameKeyAndOnlyThenTheMailbox(int code) {
        connectBoth();
        resendIsSpent();
        brevoSays(code, "x", "no");
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isFalse();
        verify(smtp, never()).send(any(), any(), any());
        assertThat(route.send(SHOP, "queue:1", LETTER, null, false)).isEqualTo(FROM_MAILBOX);
        assertThat(toBrevo).hasSize(4).extracting(b -> b.path("headers").path("idempotencyKey").asText())
                .containsOnly(toBrevo.getFirst().path("headers").path("idempotencyKey").asText());
    }

    @Test
    void aLetterBrevoAlreadyHasIsSent() {
        connectBoth();
        resendIsSpent();
        brevoSays(400, "duplicate_parameter", "idempotencyKey already used");
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isTrue();
        verify(smtp, never()).send(any(), any(), any());
    }

    @Test
    void brevoWorksWithoutResend() {
        accounts.connect(Relay.BREVO, "orders@mail.shop.test", "xkeysib-secret");
        assertThat(route.send(SHOP, "queue:1", LETTER, null, true).ok()).isTrue();
        assertThat(toResend).isZero();
        assertThat(accounts.views()).extracting(RelayAccounts.View::relay).containsExactly(Relay.BREVO);
    }

    @Test
    void theShopCountsBrevosLettersAndDoesNotAskAboveTheDaysLimit() {
        connectBoth();
        resendIsSpent();
        assertThat(usedOfBrevo()).as("the check letter").isEqualTo(1);
        route.send(SHOP, "queue:1", LETTER, null, true);
        assertThat(usedOfBrevo()).isEqualTo(2);

        settings.put("mail.brevoUsedToday", "2026-12-29 300");
        toBrevo.clear();
        assertThat(route.send(SHOP, "queue:2", LETTER, null, true)).isEqualTo(FROM_MAILBOX);
        assertThat(toBrevo).isEmpty();
        verify(store).problem(eq(Relay.BREVO), eq(Problem.QUOTA), contains("300"), any());

        clock = Clock.offset(clock, Duration.ofHours(3));
        accounts = accounts();
        assertThat(new MailRoute(accounts, smtp).send(SHOP, "queue:3", LETTER, null, true).ok()).isTrue();
        assertThat(toBrevo).as("the next day in UTC").hasSize(1);
        assertThat(usedOfBrevo()).isEqualTo(1);
    }

    private int usedOfBrevo() {
        return accounts.views().getLast().usage().used();
    }

    @Test
    void theTestLetterGoesThroughTheServiceThatWasAskedFor() {
        connectBoth();
        assertThat(route.check(SHOP, Relay.BREVO, LETTER).ok()).isTrue();
        assertThat(toBrevo).hasSize(1);
        assertThat(toResend).isZero();
        rows.remove(Relay.BREVO);
        assertThat(route.check(SHOP, Relay.BREVO, LETTER).ok()).isFalse();
        verify(smtp, never()).send(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"200|{\"authenticated\":false}", "404|{\"message\":\"no\"}", "400|{\"message\":\"Domain does not exist\"}"})
    void aDomainThatIsNotConfirmedIsNotConnectedAndGetsNoLetter(int code, String body) {
        domainStatus = code;
        domainAnswer = body;
        assertThatThrownBy(() -> accounts.connect(Relay.BREVO, "orders@mail.shop.test", "xkeysib-secret"))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(MailError.RELAY_DOMAIN);
        assertThat(askedDomains).containsExactly("/senders/domains/mail.shop.test");
        assertThat(toBrevo).isEmpty();
        assertThat(rows).isEmpty();
    }

    @Test
    void aKeyThatMayOnlySendIsConnectedByTheLetterAlone() {
        domainStatus = 403;
        domainAnswer = "{\"code\":\"permission_denied\",\"message\":\"no\"}";
        accounts.connect(Relay.BREVO, "orders@mail.shop.test", "xkeysib-secret");
        assertThat(toBrevo).hasSize(1);
        assertThat(rows).containsOnlyKeys(Relay.BREVO);
    }
}
