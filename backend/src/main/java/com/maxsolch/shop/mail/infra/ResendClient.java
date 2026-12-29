package com.maxsolch.shop.mail.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.ResendSender;
import com.maxsolch.shop.mail.domain.ResendSender.Problem;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resend, {@code POST /emails} (resend.com/docs/api-reference). 5 s to connect, 15 s for the answer, one repeat: the
 * {@code Idempotency-Key} makes it safe, Resend remembers a key for 24 hours.
 */
@Component
public class ResendClient {

    /** UNSURE = no clear answer: the letter may have been taken, or it is worth asking again a bit later. */
    public enum Outcome { TAKEN, REFUSED, UNSURE }

    /**
     * @param problem   null when taken
     * @param usedToday letters the account has used up this day (UTC), incoming ones too; only the free plan has a
     *                  daily limit, null = Resend did not say
     */
    public record Answer(Outcome outcome, Problem problem, String error, Integer usedToday) {

        public Answer(Outcome outcome, Problem problem, String error) {
            this(outcome, problem, error, null);
        }
    }

    private static final String USED_TODAY = "x-resend-daily-quota";
    private static final Duration PAUSE = Duration.ofSeconds(1);
    /** The repeat is here and not in the HTTP client: that one tells only how the last attempt ended. */
    private static final HttpClientSettings HTTP = HttpClientSettings.defaults("resend")
            .withTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(15))
            .withRetries(0, PAUSE);

    private final ResilientHttp http;
    private final ObjectMapper mapper;
    private final MailProperties props;

    public ResendClient(MailProperties props, ObjectMapper mapper, HttpClients clients) {
        this.http = clients.create(HTTP);
        this.mapper = mapper;
        this.props = props;
    }

    /**
     * @param replyTo    where the customer's answer goes: the sender's address has no inbox
     * @param attachment may be null
     * @param key        the same letter = the same key
     */
    public Answer send(ResendSender from, String replyTo, Letter letter, Letter.Attachment attachment, String key) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(props.getResendUrl().replaceAll("/+$", "") + "/emails"))
                .header("Authorization", "Bearer " + from.key())
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body(from, replyTo, letter, attachment), StandardCharsets.UTF_8))
                .build();
        Attempt first = attempt(request);
        if (first.answer().outcome() != Outcome.UNSURE && first.answered()) {
            return first.answer();
        }
        try {
            Thread.sleep(PAUSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return first.answer();
        }
        Attempt second = attempt(request);
        // No connection now says nothing about the first attempt: it may have delivered the letter
        return second.answered() ? second.answer() : first.answer();
    }

    /** @param answered false = there was no connection, so this attempt did not hand over anything */
    private record Attempt(Answer answer, boolean answered) {
    }

    private Attempt attempt(HttpRequest request) {
        try {
            HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8), false);
            Answer a = r.statusCode() / 100 == 2 ? new Answer(Outcome.TAKEN, null, null) : refusal(r.statusCode(), r.body());
            Integer used = r.headers().firstValue(USED_TODAY).filter(v -> v.matches("\\d{1,9}")).map(Integer::valueOf).orElse(null);
            return new Attempt(new Answer(a.outcome(), a.problem(), a.error(), used), true);
        } catch (ConnectException | HttpConnectTimeoutException e) {
            return new Attempt(new Answer(Outcome.REFUSED, Problem.OTHER, "Resend is not reachable"), false);
        } catch (IOException e) {
            return new Attempt(new Answer(Outcome.UNSURE, Problem.OTHER,
                    "Resend did not answer: " + e.getClass().getSimpleName()), true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(new Answer(Outcome.UNSURE, Problem.OTHER, "interrupted"), true);
        }
    }

    private String body(ResendSender from, String replyTo, Letter letter, Letter.Attachment attachment) {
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
