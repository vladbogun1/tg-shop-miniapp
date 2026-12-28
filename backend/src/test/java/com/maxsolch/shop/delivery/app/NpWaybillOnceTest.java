package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maxsolch.shop.delivery.domain.DeliveryError;
import com.maxsolch.shop.delivery.domain.NovaPoshtaException;
import com.maxsolch.shop.delivery.domain.NovaPoshtaGateway;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An unanswered save must never turn into a second waybill, whatever NP answers to the lookup afterwards. */
class NpWaybillOnceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MARK = "np.uncertain.01020304-0506-0708-090a-0b0c0d0e0f10";

    private final Map<String, String> system = new HashMap<>();
    private final NovaPoshtaGateway api = mock(NovaPoshtaGateway.class);
    private NpWaybillWriter writer;

    @BeforeEach
    void setUp() {
        when(api.props()).thenAnswer(i -> JSON.createObjectNode());
        SettingsService settings = mock(SettingsService.class);
        when(settings.system(anyString())).thenAnswer(i -> Optional.ofNullable(system.get(i.<String>getArgument(0))));
        doAnswer(i -> system.put(i.getArgument(0), i.getArgument(1))).when(settings).putSystem(anyString(), any());
        Clock clock = Clock.fixed(NpFixtures.now(), java.time.ZoneOffset.UTC);
        writer = new NpWaybillWriter(NpFixtures.accounts(api), new UnansweredSaves(settings, clock),
                new ShopZone(null), clock);
    }

    @Test
    void aFailedLookupAfterAnUnansweredSaveNeverSavesAgain() {
        markedAt("2026-11-12T07:00:00Z");
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class)))
                .thenThrow(NovaPoshtaException.unavailable("timeout"));

        assertUncertain();

        verify(api, never()).write(anyString(), anyString(), any());
        assertThat(system.get(MARK)).isNotBlank();
    }

    @Test
    void anUnreadableListIsAFailedLookupToo() {
        markedAt("2026-11-12T07:00:00Z");
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class))).thenReturn(null);

        assertUncertain();

        verify(api, never()).write(anyString(), anyString(), any());
        assertThat(system.get(MARK)).isNotBlank();
    }

    @Test
    void theFirstWaybillIsSearchedFromTheDayOfTheUnansweredSave() throws Exception {
        markedAt("2026-11-05T07:00:00Z");
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class))).thenReturn(JSON.readTree(
                "[{\"InfoRegClientBarcodes\":\"01020304\",\"IntDocNumber\":\"20450000000001\",\"Ref\":\"r1\"}]"));

        assertThat(writer.saveOnce(NpFixtures.prepared(null)).number()).isEqualTo("20450000000001");

        ArgumentCaptor<JsonNode> q = ArgumentCaptor.forClass(JsonNode.class);
        verify(api).call(eq("InternetDocument"), eq("getDocumentList"), q.capture());
        assertThat(((ObjectNode) q.getValue()).path("DateTimeFrom").asText()).isEqualTo("04.11.2026");
        assertThat(((ObjectNode) q.getValue()).path("DateTimeTo").asText()).isEqualTo("19.11.2026");
        assertThat(system.get(MARK)).isBlank();
    }

    private void markedAt(String instant) {
        system.put(MARK, String.valueOf(Instant.parse(instant).toEpochMilli()));
    }

    private void assertUncertain() {
        assertThatThrownBy(() -> writer.saveOnce(NpFixtures.prepared(null)))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.errorCode()).isEqualTo(DeliveryError.NP_UNCERTAIN));
    }
}
