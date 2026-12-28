package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maxsolch.shop.delivery.domain.DeliveryError;
import com.maxsolch.shop.delivery.domain.NovaPoshtaException;
import com.maxsolch.shop.delivery.domain.NovaPoshtaGateway;
import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.NpSaveAttempt;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An unanswered save must never turn into a second waybill, whatever NP answers to the lookup afterwards. */
class NpWaybillOnceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final SaveAttempts attempts = mock(SaveAttempts.class);
    private final NovaPoshtaGateway api = mock(NovaPoshtaGateway.class);
    private NpWaybillWriter writer;

    @BeforeEach
    void setUp() {
        when(api.props()).thenAnswer(i -> JSON.createObjectNode());
        Clock clock = Clock.fixed(NpFixtures.now(), java.time.ZoneOffset.UTC);
        writer = new NpWaybillWriter(NpFixtures.accounts(api), attempts, new ShopZone(null), clock);
    }

    @Test
    void aFailedLookupAfterAnUnansweredSaveNeverSavesAgain() {
        markedAt("2026-11-12T07:00:00Z");
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class)))
                .thenThrow(NovaPoshtaException.unavailable("timeout"));

        assertUncertain();

        verify(api, never()).write(anyString(), anyString(), any());
        verify(attempts, never()).clear(any());
    }

    @Test
    void anUnreadableListIsAFailedLookupToo() {
        markedAt("2026-11-12T07:00:00Z");
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class))).thenReturn(null);

        assertUncertain();

        verify(api, never()).write(anyString(), anyString(), any());
        verify(attempts, never()).clear(any());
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
    }

    /** The list may lag behind a request NP is still working on. */
    @Test
    void notInTheListRightAfterTheSaveIsNoReasonToSaveAgain() throws Exception {
        markedAt(NpFixtures.now().minusSeconds(30).toString());
        when(api.call(eq("InternetDocument"), eq("getDocumentList"), any(JsonNode.class))).thenReturn(JSON.readTree("[]"));

        assertUncertain();

        verify(api, never()).write(anyString(), anyString(), any());
    }

    /** The attempt is on record before anything leaves for NP; a plain «no» takes it off again. */
    @Test
    void aRefusedSaveLeavesNoAttemptBehind() {
        when(attempts.of(any())).thenReturn(Optional.empty());
        when(api.write(anyString(), anyString(), any())).thenThrow(NovaPoshtaException.rejected("no"));

        assertThatThrownBy(() -> writer.saveOnce(NpFixtures.prepared(null, NpFixtures.accounts(api).creating())))
                .isInstanceOf(NovaPoshtaException.class);

        InOrder order = inOrder(attempts, api);
        order.verify(attempts).begin(any(), any());
        order.verify(api).write(anyString(), anyString(), any());
        order.verify(attempts).clear(any());
    }

    @Test
    void anUpdateWithoutTheWaybillsOwnRefIsNeverSent() {
        assertThatThrownBy(() -> writer.update(NpFixtures.prepared(null), null)).isInstanceOf(NovaPoshtaException.class);
        verify(api, never()).write(anyString(), anyString(), any());
    }

    private void markedAt(String instant) {
        NpSaveAttempt a = new NpSaveAttempt(NpFixtures.ORDER, NpAccount.firstId(), Instant.parse(instant));
        when(attempts.of(any())).thenReturn(Optional.of(a));
        when(attempts.settled(a)).thenReturn(!Instant.parse(instant).isAfter(NpFixtures.now().minus(SaveAttempts.SETTLE)));
    }

    private void assertUncertain() {
        assertThatThrownBy(() -> writer.saveOnce(NpFixtures.prepared(null)))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.errorCode()).isEqualTo(DeliveryError.NP_UNCERTAIN));
    }
}
