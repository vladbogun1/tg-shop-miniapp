package com.maxsolch.shop.mail.infra;

import com.maxsolch.shop.mail.domain.RelaySender.Problem;
import com.maxsolch.shop.mail.infra.RelayClient.Answer;
import com.maxsolch.shop.mail.infra.RelayClient.Outcome;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Function;

/**
 * One question to a mailing service: 5 s to connect, 15 s for the answer, one repeat (the key of the letter makes it
 * safe). The repeat is here and not in the HTTP client: that one tells only how the last attempt ended.
 */
class RelayHttp {

    private static final Duration PAUSE = Duration.ofSeconds(1);

    private final String title;
    private final ResilientHttp http;

    RelayHttp(String title, HttpClients clients) {
        this.title = title;
        this.http = clients.create(HttpClientSettings.defaults(title.toLowerCase())
                .withTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(15))
                .withRetries(0, PAUSE));
    }

    /** @param reading what the service's reply means */
    Answer ask(HttpRequest request, Function<HttpResponse<String>, Answer> reading) {
        Attempt first = attempt(request, reading);
        if (first.answer().outcome() != Outcome.UNSURE && first.answered()) {
            return first.answer();
        }
        try {
            Thread.sleep(PAUSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return first.answer();
        }
        Attempt second = attempt(request, reading);
        // No connection now says nothing about the first attempt: it may have delivered the letter
        return second.answered() ? second.answer() : first.answer();
    }

    /** @param answered false = there was no connection, so this attempt did not hand over anything */
    private record Attempt(Answer answer, boolean answered) {
    }

    private Attempt attempt(HttpRequest request, Function<HttpResponse<String>, Answer> reading) {
        try {
            return new Attempt(reading.apply(
                    http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8), false)), true);
        } catch (ConnectException | HttpConnectTimeoutException e) {
            return new Attempt(new Answer(Outcome.REFUSED, Problem.OTHER, title + " is not reachable"), false);
        } catch (IOException e) {
            return new Attempt(new Answer(Outcome.UNSURE, Problem.OTHER,
                    title + " did not answer: " + e.getClass().getSimpleName()), true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(new Answer(Outcome.UNSURE, Problem.OTHER, "interrupted"), true);
        }
    }
}
