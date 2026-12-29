package com.maxsolch.shop.procurement.app;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.ReadingJson;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The JSON columns of the supplies and the answers of the AI. Unknown fields are skipped: a newer build may have written them. */
@Component
class SupplyJson {

    private static final Pattern PAGES = Pattern.compile("\"pages\"\\s*:\\s*(?=\\[)");

    private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).findAndAddModules().build();

    <T> T read(String text, Class<T> type) {
        try {
            return mapper.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(type.getSimpleName() + " of a supply is unreadable", e);
        }
    }

    String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(value.getClass().getSimpleName() + " of a supply cannot be written", e);
        }
    }

    static byte[] sha256(String s) {
        return sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The AI may wrap its answer in a fence, say a word before it, repeat the form it was given or lose a brace: what is looked for
     * is the list of the pages itself. The last whole one is the answer; what is in it is checked as strictly as ever.
     */
    Reading reading(String answer, Set<String> asked) throws ReadingJson.Unusable {
        JsonNode pages = null;
        Matcher m = PAGES.matcher(answer);
        while (m.find()) {
            try (JsonParser p = mapper.createParser(answer.substring(m.end()))) {
                JsonNode found = mapper.readTree(p);
                pages = found != null && !found.isEmpty() ? found : pages;
            } catch (IOException e) {
                // cut off or not a list at all: an earlier one may be whole
            }
        }
        return ReadingJson.parse(pages, asked);
    }
}
