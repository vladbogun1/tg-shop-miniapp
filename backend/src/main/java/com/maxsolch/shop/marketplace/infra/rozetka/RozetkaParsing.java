package com.maxsolch.shop.marketplace.infra.rozetka;

import com.fasterxml.jackson.databind.JsonNode;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rozetka answers into the port's records. Only what the shop uses is read; the buyer's name and phone of an order
 * are not read at all. Money comes as text ({@code "28899.00"}), times as Kyiv local time {@code yyyy-MM-dd HH:mm:ss}.
 */
final class RozetkaParsing {

    private RozetkaParsing() {
    }

    static RozetkaGateway.Chunk<RozetkaGateway.Item> items(JsonNode content) {
        List<RozetkaGateway.Item> rows = new ArrayList<>();
        for (JsonNode i : content.path("items")) {
            if (!i.path("id").canConvertToLong() || i.path("id").asLong() <= 0) {
                continue;
            }
            rows.add(new RozetkaGateway.Item(i.path("id").asLong(), text(i, "name_ua", "name"), text(i, "article"),
                    minor(i.path("price")), i.path("stock_quantity").asInt(0), text(i, "url"), text(i, "photo_preview")));
        }
        return new RozetkaGateway.Chunk<>(rows, pageCount(content));
    }

    static RozetkaGateway.Chunk<RozetkaGateway.Order> orders(JsonNode content) {
        List<RozetkaGateway.Order> rows = new ArrayList<>();
        for (JsonNode o : content.path("orders")) {
            if (!o.path("id").canConvertToLong() || o.path("id").asLong() <= 0) {
                continue;
            }
            List<RozetkaGateway.Purchase> purchases = new ArrayList<>();
            for (JsonNode p : o.path("purchases")) {
                purchases.add(new RozetkaGateway.Purchase(p.path("id").asLong(), p.path("item_id").asLong(),
                        text(p, "item_name"), p.path("quantity").asInt(0), minor(p.path("price"))));
            }
            JsonNode group = o.path("status_group");
            JsonNode total = o.hasNonNull("amount_with_discount") ? o.path("amount_with_discount") : o.path("amount");
            rows.add(new RozetkaGateway.Order(o.path("id").asLong(), o.path("status").asInt(),
                    group.canConvertToInt() ? group.asInt() : null, minor(total),
                    time(o.path("created")), time(o.path("changed")), List.copyOf(purchases)));
        }
        return new RozetkaGateway.Chunk<>(rows, pageCount(content));
    }

    /** {@code "28899.00"} or a number → kopecks; anything else → 0. */
    static long minor(JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) {
            return 0;
        }
        try {
            return new BigDecimal(v.asText().trim()).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return 0;
        }
    }

    static LocalDateTime time(JsonNode v) {
        if (v == null || !v.isTextual() || v.asText().isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(v.asText().trim(), RozetkaApiClient.TIME);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Rozetka's {@code errors}: an object with message/description, or a list of them. */
    static String errorText(JsonNode errors) {
        if (errors == null || errors.isMissingNode() || errors.isNull()) {
            return "";
        }
        if (errors.isTextual()) {
            return errors.asText();
        }
        if (errors.isArray()) {
            List<String> parts = new ArrayList<>();
            errors.forEach(e -> parts.add(errorText(e)));
            return String.join("; ", parts);
        }
        String message = errors.path("message").asText("");
        String description = errors.path("description").asText("");
        String joined = description.isBlank() || description.equals(message) ? message : message + ": " + description;
        return joined.isBlank() ? errors.toString() : joined;
    }

    static boolean tokenError(String error) {
        return error.toLowerCase(Locale.ROOT).contains("token");
    }

    private static int pageCount(JsonNode content) {
        return Math.max(1, content.path("_meta").path("pageCount").asInt(1));
    }

    private static String text(JsonNode node, String... fields) {
        for (String f : fields) {
            JsonNode v = node.path(f);
            if (v.isTextual() && !v.asText().isBlank()) {
                return v.asText();
            }
        }
        return null;
    }
}
