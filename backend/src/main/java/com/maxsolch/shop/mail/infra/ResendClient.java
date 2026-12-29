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

/**
 * Resend, {@code POST /emails} (resend.com/docs/api-reference). It remembers an {@code Idempotency-Key} for 24 hours.
 * How many letters of the day are used up it says itself, incoming ones too; a paid plan has no daily limit and no
 * number.
 */
@Component
public class ResendClient implements RelayClient {

    private static final String USED_TODAY = "x-resend-daily-quota";

    private final RelayHttp http;
    private final ObjectMapper mapper;
    private final MailProperties props;

    public ResendClient(MailProperties props, ObjectMapper mapper, HttpClients clients) {
        this.http = new RelayHttp(Relay.RESEND.title(), clients);
        this.mapper = mapper;
        this.props = props;
    }

    @Override
    public Relay relay() {
        return Relay.RESEND;
    }

    @Override
    public Answer send(RelaySender from, String replyTo, Letter letter, Letter.Attachment attachment, String key) {
        return http.ask(HttpRequest.newBuilder(URI.create(props.getResendUrl().replaceAll("/+$", "") + "/emails"))
                .header("Authorization", "Bearer " + from.key())
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body(from, replyTo, letter, attachment), StandardCharsets.UTF_8))
                .build(), this::read);
    }

    private Answer read(HttpResponse<String> r) {
        Answer a = r.statusCode() / 100 == 2 ? Answer.taken() : refusal(r.statusCode(), r.body());
        Integer used = r.headers().firstValue(USED_TODAY).filter(v -> v.matches("\\d{1,9}")).map(Integer::valueOf).orElse(null);
        return new Answer(a.outcome(), a.problem(), a.error(), used);
    }

    private String body(RelaySender from, String replyTo, Letter letter, Letter.Attachment attachment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", props.getFromName() + " <" + from.address() + ">");
        body.put("to", List.of(letter.to()));
        body.put("reply_to", replyTo);
        body.put("subject", letter.subject());
        body.put("html", letter.html());
        body.put("text", letter.text());
        body.put("headers", Map.of("Auto-Submitted", "auto-generated"));
        if (attachment != null) {
            body.put("attachments", List.of(Map.of("filename", attachment.fileName(),
                    "content", Base64.getEncoder().encodeToString(attachment.bytes()))));
        }
        try {
            return mapper.writeValueAsString(body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code {"statusCode":401,"name":"validation_error","message":"API key is invalid"}} */
    private Answer refusal(int status, String body) {
        String name = "";
        String message = "";
        try {
            JsonNode json = mapper.readTree(body == null ? "" : body);
            name = json.path("name").asText("");
            message = json.path("message").asText("");
        } catch (IOException e) {
            message = "not a JSON answer";
        }
        String error = ("Resend " + status + " " + name + ": " + message).replaceAll("\\s+", " ").trim();
        if (name.endsWith("_quota_exceeded")) {
            return new Answer(Outcome.REFUSED, Problem.QUOTA, error);
        }
        // 409: the same letter is being taken right now
        if (status == 429 || status == 409 || status >= 500) {
            return new Answer(Outcome.UNSURE, Problem.OTHER, error);
        }
        if (status == 401 || name.endsWith("_api_key")) {
            return new Answer(Outcome.REFUSED, Problem.KEY, error);
        }
        return new Answer(Outcome.REFUSED, status == 403 ? Problem.DOMAIN : Problem.OTHER, error);
    }
}
