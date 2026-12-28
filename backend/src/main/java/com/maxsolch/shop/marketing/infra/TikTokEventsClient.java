package com.maxsolch.shop.marketing.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.marketing.domain.AdEvent;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TikTok Events API 2.0. The only place that knows its format. Sends the click id and what happened, never a phone,
 * e-mail, name or address. TikTok answers HTTP 200 to refused events too: the verdict is {@code code} in the body.
 */
@Component
public class TikTokEventsClient {

    /** {@code error} is null when accepted; {@code permanent}: the same event will be refused again. */
    public record Result(String error, boolean permanent) {

        static final Result OK = new Result(null, false);

        public boolean ok() {
            return error == null;
        }
    }

    /** TikTok's code for a malformed event; everything else (token, limits, their failure) can pass later. */
    private static final int INVALID_PARAMS = 40002;
    private static final int BAD_REQUEST = 400;

    /** Repeats are the outbox's business, the event id makes them safe. */
    private static final HttpClientSettings HTTP = HttpClientSettings.defaults("tiktok-events")
            .withTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(10));

    private final MarketingProperties props;
    private final ObjectMapper json;
    private final ResilientHttp http;

    public TikTokEventsClient(MarketingProperties props, ObjectMapper json, HttpClients clients) {
        this.props = props;
        this.json = json;
        this.http = clients.create(HTTP);
    }

    public Result send(AdEvent event, String ttclid) {
        MarketingProperties.Tiktok tiktok = props.getMarketing().getTiktok();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(tiktok.getApiUrl().trim()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("Access-Token", tiktok.getAccessToken().trim())
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body(event, ttclid))))
                    .build();
            return verdict(http.send(request, HttpResponse.BodyHandlers.ofString()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("interrupted", false);
        } catch (IOException | RuntimeException e) {
            return new Result(e.getClass().getSimpleName(), false);
        }
    }

    private Result verdict(HttpResponse<String> res) throws IOException {
        if (res.statusCode() != 200) {
            return new Result("HTTP " + res.statusCode(), res.statusCode() == BAD_REQUEST);
        }
        JsonNode body = json.readTree(res.body());
        int code = body.path("code").asInt(-1);
        return code == 0 ? Result.OK
                : new Result(code + " " + body.path("message").asText(""), code == INVALID_PARAMS);
    }

    Map<String, Object> body(AdEvent event, String ttclid) {
        MarketingProperties.Tiktok tiktok = props.getMarketing().getTiktok();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("event", event.type().wire());
        data.put("event_time", event.occurredAt().getEpochSecond());
        data.put("event_id", event.key());
        data.put("user", Map.of("ttclid", ttclid));
        data.put("page", Map.of("url", url(event.payload().path())));
        data.put("properties", properties(event.payload()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("event_source", "web");
        body.put("event_source_id", tiktok.getPixelId().trim());
        if (tiktok.getTestEventCode() != null && !tiktok.getTestEventCode().isBlank()) {
            body.put("test_event_code", tiktok.getTestEventCode().trim());
        }
        body.put("data", List.of(data));
        return body;
    }

    private static Map<String, Object> properties(AdEvent.Payload p) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content_type", "product");
        if (p.valueMinor() != null) {
            out.put("currency", "UAH");
            out.put("value", uah(p.valueMinor()));
        }
        if (!p.items().isEmpty()) {
            out.put("contents", p.items().stream().map(i -> Map.of("content_id", i.id(), "quantity", i.quantity(),
                    "price", uah(i.priceMinor()))).toList());
        }
        return out;
    }

    private String url(String path) {
        String base = props.getSite().getBaseUrl() == null ? "" : props.getSite().getBaseUrl().replaceAll("/+$", "");
        return base + (path == null ? "/" : path);
    }

    private static BigDecimal uah(long minor) {
        return BigDecimal.valueOf(minor, 2);
    }
}
