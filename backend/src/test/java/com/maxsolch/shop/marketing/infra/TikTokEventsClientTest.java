package com.maxsolch.shop.marketing.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.marketing.domain.AdEvent;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.HttpClientsProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The format TikTok expects, and its way to refuse an event inside an HTTP 200. */
class TikTokEventsClientTest {

    private static final Instant AT = Instant.parse("2026-12-27T10:00:00Z");

    private final ObjectMapper json = new ObjectMapper();
    private final AtomicReference<String> received = new AtomicReference<>();
    private final AtomicReference<String> token = new AtomicReference<>();
    private HttpServer server;
    private int status = 200;
    private String answer = "{\"code\":0,\"message\":\"OK\"}";
    private TikTokEventsClient client;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            received.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            token.set(ex.getRequestHeaders().getFirst("Access-Token"));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        MarketingProperties props = new MarketingProperties();
        props.getSite().setBaseUrl("https://shop.test/");
        props.getMarketing().getTiktok().setPixelId("PIXEL");
        props.getMarketing().getTiktok().setAccessToken("secret");
        props.getMarketing().getTiktok().setApiUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        client = new TikTokEventsClient(props, json, new HttpClients(new HttpClientsProperties()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsThePurchaseWithoutAnythingPersonal() throws Exception {
        assertThat(client.send(purchase(0), "click").ok()).isTrue();

        assertThat(token.get()).isEqualTo("secret");
        JsonNode body = json.readTree(received.get());
        assertThat(body.path("event_source_id").asText()).isEqualTo("PIXEL");
        assertThat(body.has("test_event_code")).isFalse();
        JsonNode event = body.path("data").path(0);
        assertThat(event.path("event").asText()).isEqualTo("Purchase");
        assertThat(event.path("event_time").asLong()).isEqualTo(AT.getEpochSecond());
        assertThat(event.path("event_id").asText()).isEqualTo("purchase:1");
        assertThat(event.path("user").toString()).isEqualTo("{\"ttclid\":\"click\"}");
        assertThat(event.path("page").path("url").asText()).isEqualTo("https://shop.test/checkout");
        assertThat(event.path("properties").path("value").decimalValue()).isEqualByComparingTo("1234.50");
        assertThat(event.path("properties").path("currency").asText()).isEqualTo("UAH");
        assertThat(event.path("properties").path("contents").path(0).path("content_id").asText()).isEqualTo("p1");
    }

    @Test
    void aRefusalInsideHttp200IsNotASuccess() {
        answer = "{\"code\":40002,\"message\":\"bad event\"}";
        assertThat(client.send(purchase(0), "click")).satisfies(r -> {
            assertThat(r.ok()).isFalse();
            assertThat(r.permanent()).isTrue();
        });
        answer = "{\"code\":40105,\"message\":\"token\"}";
        assertThat(client.send(purchase(0), "click").permanent()).isFalse();
        status = 503;
        assertThat(client.send(purchase(0), "click")).satisfies(r -> {
            assertThat(r.error()).isEqualTo("HTTP 503");
            assertThat(r.permanent()).isFalse();
        });
    }

    @Test
    void retriesSlowDownAndEnd() {
        assertThat(purchase(0).backoff()).isEqualTo(Duration.ofMinutes(1));
        assertThat(purchase(4).backoff()).isEqualTo(Duration.ofMinutes(16));
        assertThat(purchase(60).backoff()).isEqualTo(Duration.ofHours(6));
        assertThat(purchase(8).lastAttempt()).isFalse();
        assertThat(purchase(9).lastAttempt()).isTrue();
        assertThat(purchase(0).expired(AT.plus(Duration.ofDays(5)))).isFalse();
        assertThat(purchase(0).expired(AT.plus(Duration.ofDays(7)))).isTrue();
    }

    private static AdEvent purchase(int attempts) {
        return new AdEvent(1, "purchase:1", AdEvent.Type.PURCHASE, new byte[16],
                new AdEvent.Payload("/checkout", 123_450L, List.of(new AdEvent.Item("p1", 1, 123_450))), attempts, AT);
    }
}
