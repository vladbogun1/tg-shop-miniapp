package com.maxsolch.shop.procurement.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;
import com.maxsolch.shop.procurement.domain.SupplyOcr;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The recognizer over HTTP (internal, like the cut-out): 2 s to connect, 30 s for a picture, one more try when the
 * network failed. The pictures are never logged and neither is what was read.
 */
@Slf4j
@Component
public class OcrHttp implements SupplyOcr {

    private static final HttpClientSettings HTTP = HttpClientSettings.defaults("supply-ocr")
            .withTimeouts(Duration.ofSeconds(2), Duration.ofSeconds(30)).withRetries(1, Duration.ofMillis(300)).withHttp11();
    private static final int WORDS = 2000;

    private final ResilientHttp http;
    private final ObjectMapper json;
    private final String url;
    private final Abilities abilities;

    public OcrHttp(SupplyProperties props, HttpClients clients, ObjectMapper json) {
        this.http = clients.create(HTTP);
        this.json = json;
        this.url = props.getOcrUrl() == null ? "" : props.getOcrUrl().replaceAll("/+$", "");
        this.abilities = url.isBlank() ? Abilities.NONE : new Abilities(props.isOcrNumbers(), props.isOcrChinese());
    }

    @Override
    public boolean on() {
        return !url.isBlank();
    }

    @Override
    public Abilities abilities() {
        return abilities;
    }

    @Override
    public OcrPage recognize(String pageId, byte[] image, String mime) {
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url + "/v1/recognize")).header("Content-Type", mime)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(image)).build(), HttpResponse.BodyHandlers.ofByteArray(), true);
            if (r.statusCode() == 200) {
                return page(pageId, json.readTree(r.body()));
            }
            log.warn("supply-ocr answered {} for page {}", r.statusCode(), pageId);
        } catch (Exception e) {
            log.warn("supply-ocr failed for page {}: {}", pageId, e.toString());
        }
        return new OcrPage(pageId, List.of());
    }

    static OcrPage page(String pageId, JsonNode answer) {
        int w = answer.path("width").asInt();
        int h = answer.path("height").asInt();
        List<OcrPage.Word> words = new ArrayList<>();
        for (JsonNode t : answer.path("tokens")) {
            JsonNode polygon = t.path("polygon");
            if (w <= 0 || h <= 0 || polygon.isEmpty() || t.path("text").asText().isBlank() || words.size() == WORDS) {
                continue;
            }
            int left = 1000;
            int top = 1000;
            int right = 0;
            int bottom = 0;
            for (JsonNode p : polygon) {
                int x = Math.clamp(Math.round(1000 * p.path(0).asDouble() / w), 0, 1000);
                int y = Math.clamp(Math.round(1000 * p.path(1).asDouble() / h), 0, 1000);
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x);
                bottom = Math.max(bottom, y);
            }
            words.add(new OcrPage.Word(t.path("text").asText(), t.path("score").asDouble(), new Box(left, top, right, bottom)));
        }
        return new OcrPage(pageId, words);
    }
}
