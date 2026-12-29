package com.maxsolch.shop.procurement.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.ReadingJson;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;

/** The JSON columns of the supplies and the answers of the AI. Unknown fields are skipped: a newer build may have written them. */
@Component
class SupplyJson {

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

    /** The AI may wrap its answer in a fence or say a word before it. */
    Reading reading(String answer, Set<String> asked) throws ReadingJson.Unusable {
        int from = answer.indexOf('{');
        int to = answer.lastIndexOf('}');
        try {
            return ReadingJson.parse(from < 0 || to < from ? null : mapper.readTree(answer.substring(from, to + 1)), asked);
        } catch (JsonProcessingException e) {
            return ReadingJson.parse(null, asked);
        }
    }
}
