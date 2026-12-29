package com.maxsolch.shop.mail.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender;
import com.maxsolch.shop.mail.domain.RelaySender.Problem;
import com.maxsolch.shop.platform.http.HttpClients;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brevo, {@code POST /smtp/email} (developers.brevo.com/reference/send-transac-email). It remembers an
 * {@code idempotencyKey} for 30 minutes: enough for the first repeats of the queue, not for those hours later.
 */
@Component
public class BrevoClient implements RelayClient {

    private final RelayHttp http;
    private final ObjectMapper mapper;
    private final MailProperties props;

    public BrevoClient(MailProperties props, ObjectMapper mapper, HttpClients clients) {
        this.http = new RelayHttp(Relay.BREVO.title(), clients);
        this.mapper = mapper;
        this.props = props;
    }

    @Override
    public Relay relay() {
        return Relay.BREVO;
    }

    /** Some mistakes Brevo finds only after it has said yes to the letter, so the domain is asked about on its own. */
    @Override
    public Answer check(RelaySender from) {
        String domain = from.address().substring(from.address().indexOf('@') + 1);
        return http.ask(request("/senders/domains/" + domain, from).GET().build(), r -> {
            JsonNode json = json(r.body());
            boolean unknown = r.statusCode() == 404 || json.path("message").asText("").contains("Domain does not exist");
            if (unknown || r.statusCode() == 200 && !json.path("authenticated").asBoolean(true)) {
                return new Answer(Outcome.REFUSED, Problem.DOMAIN, "Brevo: the domain " + domain + " is not authenticated");
            }
            // A key that may only send does not see domains: the letter tells the rest
            return Answer.taken();
        });
    }

    @Override
    public Answer send(RelaySender from, String replyTo, Letter letter, Letter.Attachment attachment, String key) {
        return http.ask(request("/smtp/email", from)
                .POST(HttpRequest.BodyPublishers.ofString(body(from, replyTo, letter, attachment, key), StandardCharsets.UTF_8))
                .build(), r -> r.statusCode() / 100 == 2 ? Answer.taken() : refusal(r));
    }

    private HttpRequest.Builder request(String path, RelaySender from) {
        return HttpRequest.newBuilder(URI.create(props.getBrevoUrl().replaceAll("/+$", "") + path))
                .header("api-key", from.key())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json");
    }

    private String body(RelaySender from, String replyTo, Letter letter, Letter.Attachment attachment, String key) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", Map.of("name", props.getFromName(), "email", from.address()));
        body.put("to", List.of(Map.of("email", letter.to())));
        body.put("replyTo", Map.of("email", replyTo));
        body.put("subject", letter.subject());
        body.put("htmlContent", letter.html());
        body.put("textContent", letter.text());
        body.put("headers", Map.of("Auto-Submitted", "auto-generated", "idempotencyKey", uuid(key)));
        if (attachment != null) {
            body.put("attachment", List.of(Map.of("name", attachment.fileName(),
                    "content", Base64.getEncoder().encodeToString(attachment.bytes()))));
        }
        try {
            return mapper.writeValueAsString(body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Brevo takes only a UUID: the first half of the key with the marks of a version 4 one, in case it checks them. */
    private static String uuid(String key) {
        long high = Long.parseUnsignedLong(key.substring(0, 16), 16);
        long low = Long.parseUnsignedLong(key.substring(16, 32), 16);
        return new UUID(high & ~0xF000L | 0x4000L, low & ~(0b11L << 62) | 0b10L << 62).toString();
    }

    /** {@code {"code":"unauthorized","message":"Key not found"}} */
    private Answer refusal(HttpResponse<String> r) {
        int status = r.statusCode();
        JsonNode json = json(r.body());
        String code = json.path("code").asText("");
        String message = json.path("message").asText("");
        String error = ("Brevo " + status + " " + code + ": " + message).replaceAll("\\s+", " ").trim();
        // The key is ours and one per letter: Brevo has this letter from the attempt whose answer got lost
        if (code.equals("duplicate_parameter")) {
            return Answer.taken();
        }
        if (code.equals("not_enough_credits")) {
            return new Answer(Outcome.REFUSED, Problem.QUOTA, error);
        }
        if (status == 429 || status >= 500) {
            return new Answer(Outcome.UNSURE, Problem.OTHER, error);
        }
        if (status == 401) {
            return new Answer(Outcome.REFUSED, Problem.KEY, error);
        }
        return new Answer(Outcome.REFUSED, message.toLowerCase().contains("sender") ? Problem.DOMAIN : Problem.OTHER, error);
    }

    private JsonNode json(String body) {
        try {
            return mapper.readTree(body == null ? "" : body);
        } catch (IOException e) {
            return mapper.createObjectNode().put("message", "not a JSON answer");
        }
    }
}
