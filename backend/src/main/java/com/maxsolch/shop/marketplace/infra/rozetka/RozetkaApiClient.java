package com.maxsolch.shop.marketplace.infra.rozetka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.marketplace.domain.MarketplaceException;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.infra.MarketplaceProperties;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;

/**
 * Rozetka Seller API over {@code platform.http}. Reads (GET) are retried twice on a network error or 502/503/504; the
 * login (POST) is never repeated blindly. {@code app.marketplace.rozetka.http-enabled=false} (the default) refuses
 * every call before it leaves the server. Neither the password nor the token reaches a log.
 *
 * <p>Calls that would change something at Rozetka (stock, status, messages, items) are not here on purpose; and
 * {@code GET /messages/{id}} must never be added for reading chats: it marks the chat read for the seller.
 */
@Slf4j
@Component
public class RozetkaApiClient implements RozetkaGateway {

    static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    private final MarketplaceProperties props;
    private final ObjectMapper mapper;
    private final ResilientHttp http;

    public RozetkaApiClient(MarketplaceProperties props, ObjectMapper mapper, HttpClients clients) {
        this.props = props;
        this.mapper = mapper;
        int timeout = Math.max(5, props.getRozetka().getTimeoutSeconds());
        this.http = clients.create(HttpClientSettings.defaults("rozetka-seller")
                .withTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(timeout))
                .withRetries(2, Duration.ofMillis(500)));
    }

    @Override
    public Session login(String username, String password) {
        var body = mapper.createObjectNode();
        body.put("username", username);
        body.put("password", Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8)));
        HttpRequest request = request("/sites")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        JsonNode content = call(request, "вход", false);
        String token = content.path("access_token").asText("");
        JsonNode market = content.path("market");
        if (token.isBlank() || !market.path("id").canConvertToLong()) {
            throw MarketplaceException.rejected("Розетка не вернула токен или магазин");
        }
        return new Session(token, market.path("id").asLong(), market.path("title").asText(null));
    }

    @Override
    public Chunk<Item> items(String token, int page) {
        JsonNode content = get(token, "/items/search?page=" + Math.max(1, page), "товары");
        return RozetkaParsing.items(content);
    }

    @Override
    public Chunk<Order> orders(String token, LocalDateTime changedFrom, int page) {
        String query = "/orders/search?types=1&expand=purchases&page=" + Math.max(1, page)
                + (changedFrom == null ? "" : "&changed_from=" + URLEncoder.encode(TIME.format(changedFrom), StandardCharsets.UTF_8));
        JsonNode content = get(token, query, "заказы");
        return RozetkaParsing.orders(content);
    }

    private JsonNode get(String token, String pathAndQuery, String what) {
        HttpRequest request = request(pathAndQuery)
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return call(request, what, true);
    }

    private HttpRequest.Builder request(String pathAndQuery) {
        String base = props.getRozetka().getApiUrl();
        return HttpRequest.newBuilder()
                .uri(URI.create((base == null || base.isBlank() ? "https://api-seller.rozetka.com.ua" : base) + pathAndQuery))
                .header("Accept", "application/json")
                .header("Content-Language", "uk");
    }

    private JsonNode call(HttpRequest request, String what, boolean read) {
        if (!props.getRozetka().isHttpEnabled()) {
            throw MarketplaceException.httpDisabled();
        }
        HttpResponse<String> resp;
        try {
            resp = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8), read);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw MarketplaceException.unavailable("запрос прерван (" + what + ")");
        } catch (IOException e) {
            log.warn("Rozetka {} failed: {}", what, e.getClass().getSimpleName());
            throw MarketplaceException.unavailable("Розетка не ответила (" + what + "): " + e.getClass().getSimpleName());
        }
        if (read && resp.statusCode() == 401) {
            throw MarketplaceException.tokenExpired();
        }
        if (resp.statusCode() >= 500 || resp.statusCode() == 429) {
            throw MarketplaceException.unavailable("Розетка ответила HTTP " + resp.statusCode() + " (" + what + ")");
        }
        JsonNode root;
        try {
            root = mapper.readTree(resp.body());
        } catch (IOException e) {
            throw MarketplaceException.unavailable("Розетка ответила не JSON, HTTP " + resp.statusCode() + " (" + what + ")");
        }
        if (!root.path("success").asBoolean(false)) {
            String error = RozetkaParsing.errorText(root.path("errors"));
            if (read && RozetkaParsing.tokenError(error)) {
                throw MarketplaceException.tokenExpired();
            }
            throw MarketplaceException.rejected(error.isBlank() ? "HTTP " + resp.statusCode() : error);
        }
        return root.path("content");
    }
}
