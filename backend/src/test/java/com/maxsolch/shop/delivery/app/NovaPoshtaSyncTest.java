package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.domain.NovaPoshtaApi;
import com.maxsolch.shop.delivery.domain.NovaPoshtaCity;
import com.maxsolch.shop.delivery.domain.NovaPoshtaWarehouse;
import com.maxsolch.shop.delivery.infra.DeliveryProperties;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.delivery.infra.NovaPoshtaCityRepository;
import com.maxsolch.shop.delivery.infra.NovaPoshtaWarehouseRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Nova Poshta directory sync: what is asked of the API, what is stored, how a bad answer is reported. */
class NovaPoshtaSyncTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String answer = "{\"data\":[]}";

    private NovaPoshtaWarehouseRepository warehouses;
    private NovaPoshtaCityRepository cities;
    private SettingsService settings;
    private NovaPoshtaSyncService sync;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = answer.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        warehouses = mock(NovaPoshtaWarehouseRepository.class);
        cities = mock(NovaPoshtaCityRepository.class);
        settings = mock(SettingsService.class);
        when(warehouses.findById(anyString())).thenReturn(Optional.empty());
        when(cities.findById(anyString())).thenReturn(Optional.empty());
        DeliveryProperties props = new DeliveryProperties();
        props.getNovaposhta().setApiUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        props.getNovaposhta().setApiKey("test-key");
        sync = TestSync.create(props, warehouses, cities, settings);
    }

    /** The getWarehouses reads only (each run first asks getWarehouseTypes). */
    private List<String> pages() {
        return bodies.stream().filter(b -> b.contains("\"getWarehouses\"")).toList();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asksForWarehousesPageOneAndStoresWarehousesWithTheirCities() throws Exception {
        answer = "{\"data\":[{\"Ref\":\"w1\",\"CityRef\":\"c1\",\"CityDescription\":\"Kyiv\",\"Number\":\"5\","
                + "\"Description\":\"Branch 5\",\"TypeOfWarehouse\":\"t\",\"Latitude\":\"50.4\",\"Longitude\":\"30.5\","
                + "\"SettlementAreaDescription\":\"Kyivska\"},{\"Ref\":\"w2\",\"CityRef\":\"c1\",\"CityDescription\":\"Kyiv\"}]}";

        sync.sync();

        JsonNode asked = JSON.readTree(pages().get(0));
        assertThat(asked.path("apiKey").asText()).isEqualTo("server-key");
        assertThat(asked.path("modelName").asText()).isEqualTo("AddressGeneral");
        assertThat(asked.path("calledMethod").asText()).isEqualTo("getWarehouses");
        assertThat(asked.path("methodProperties").path("Page").asText()).isEqualTo("1");
        assertThat(asked.path("methodProperties").path("Limit").asText()).isEqualTo("500");
        assertThat(pages()).hasSize(1);
        assertThat(JSON.readTree(bodies.get(0)).path("calledMethod").asText()).isEqualTo("getWarehouseTypes");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NovaPoshtaWarehouse>> saved = ArgumentCaptor.forClass(List.class);
        verify(warehouses).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(NovaPoshtaWarehouse::getRef).containsExactly("w1", "w2");
        assertThat(saved.getValue().get(0).getLat()).isEqualTo(50.4);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<NovaPoshtaCity>> savedCities = ArgumentCaptor.forClass(Iterable.class);
        verify(cities).saveAll(savedCities.capture());
        List<NovaPoshtaCity> cityList = new ArrayList<>();
        savedCities.getValue().forEach(cityList::add);
        assertThat(cityList).hasSize(1);
        assertThat(cityList.get(0).getName()).isEqualTo("Kyiv");
        assertThat(cityList.get(0).getArea()).isEqualTo("Kyivska");
        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_SUMMARY), eq("отделений: 2, городов: 1"));
    }

    @Test
    void aNon200AnswerIsAnErrorNotASuccess() throws Exception {
        status = 403;
        answer = "oops";

        sync.sync();

        verify(warehouses, never()).saveAll(any());
        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), anyString());
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_AT), anyString());
    }

    @Test
    void successFalseInA200AnswerIsAnErrorWithTheApiReason() throws Exception {
        answer = "{\"success\":false,\"data\":[],\"errors\":[\"API key expired\"]}";

        sync.sync();

        verify(warehouses, never()).saveAll(any());
        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), contains("API key expired"));
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_AT), anyString());
    }

    @Test
    void anAnswerWithoutADataListIsAnError() throws Exception {
        answer = "{\"success\":true}";

        sync.sync();

        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), anyString());
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_AT), anyString());
    }

    @Test
    void aFailureOnALaterPageIsNotTheEndOfTheDirectory() throws Exception {
        StringBuilder full = new StringBuilder("{\"data\":[");
        for (int i = 0; i < 500; i++) {
            full.append(i == 0 ? "" : ",").append("{\"Ref\":\"w").append(i).append("\",\"CityRef\":\"c1\"}");
        }
        String firstPage = full.append("]}").toString();
        server.removeContext("/");
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            boolean pageOne = body.contains("\"Page\":\"1\"");
            byte[] out = (pageOne ? firstPage : "{\"success\":false,\"errors\":[\"down\"]}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });

        sync.sync();

        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), contains("down"));
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_AT), anyString());
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_SUMMARY), anyString());
        verify(warehouses, never()).deleteAll();
        verify(warehouses, never()).deleteAllInBatch();
    }

    @Test
    void aSecondRunWhileOneIsGoingIsSkipped() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server.removeContext("/");
        server.createContext("/", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            inside.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] out = "{\"data\":[{\"Ref\":\"w1\",\"CityRef\":\"c1\"}]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        Thread first = new Thread(() -> {
            try {
                sync.sync();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        sync.sync(); // overlaps: must return at once without asking the API again
        int whileRunning = bodies.size();
        release.countDown();
        first.join(5_000);

        assertThat(whileRunning).isEqualTo(1);
        assertThat(pages()).hasSize(1);
    }

    @Test
    void withoutAnApiUrlNothingIsAsked() throws Exception {
        NovaPoshtaSyncService idle = TestSync.create(new DeliveryProperties(), warehouses, cities, settings);

        idle.sync();

        assertThat(bodies).isEmpty();
    }

    @Test
    void swappedCoordinatesAreStoredTheRightWayRound() {
        NovaPoshtaUpsertService upsert = new NovaPoshtaUpsertService(cities, warehouses);
        NovaPoshtaApi.ApiWarehouse swapped = new NovaPoshtaApi.ApiWarehouse("w9", "c9", null, null, null, null,
                "36.37", "49.95", null);

        Map<String, NovaPoshtaCity> seen = new LinkedHashMap<>();
        upsert.upsertPage(List.of(swapped), seen);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NovaPoshtaWarehouse>> saved = ArgumentCaptor.forClass(List.class);
        verify(warehouses).saveAll(saved.capture());
        assertThat(saved.getValue().get(0).getLat()).isEqualTo(49.95);
        assertThat(saved.getValue().get(0).getLng()).isEqualTo(36.37);
        assertThat(seen).containsKey("c9");
        assertThat(seen.get("c9").getName()).isEqualTo("c9");
    }

    @Test
    void aGatewayHiccupIsRetriedAndTheSyncStillSucceeds() throws Exception {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        server.removeContext("/");
        server.createContext("/", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean first = calls.getAndIncrement() == 0;
            byte[] out = (first ? "busy" : "{\"data\":[{\"Ref\":\"w1\",\"CityRef\":\"c1\"}]}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(first ? 503 : 200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });

        sync.sync();

        // The first read (getWarehouseTypes) hit the hiccup and was asked again; the page was read once.
        assertThat(bodies).hasSize(3);
        assertThat(bodies.get(0)).isEqualTo(bodies.get(1));
        assertThat(pages()).hasSize(1);
        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_SUMMARY), eq("отделений: 1, городов: 1"));
    }

    @Test
    void successIsStampedWithTheInjectedClock() throws Exception {
        java.time.Instant at = java.time.Instant.parse("2026-10-30T03:30:00Z");
        NovaPoshtaSyncService fixed = TestSync.create(propsFor(server), warehouses, cities, settings,
                java.time.Clock.fixed(at, java.time.ZoneOffset.UTC));
        answer = "{\"data\":[{\"Ref\":\"w1\",\"CityRef\":\"c1\"}]}";

        fixed.sync();

        verify(settings).putSystem(NovaPoshtaSyncStatus.LAST_SYNC_AT, at.toString());
    }

    @Test
    void theNightlyTriggerHonoursTheSwitchInSettings() throws Exception {
        when(settings.getBool(com.maxsolch.shop.delivery.app.DeliverySettings.NOVAPOSHTA_AUTO_SYNC)).thenReturn(false);

        new NovaPoshtaJobs(sync).nightlySync();
        Thread.sleep(300);

        assertThat(bodies).isEmpty();
    }

    @Test
    void theNightlyTriggerSyncsWhenSwitchedOn() throws Exception {
        when(settings.getBool(com.maxsolch.shop.delivery.app.DeliverySettings.NOVAPOSHTA_AUTO_SYNC)).thenReturn(true);

        new NovaPoshtaJobs(sync).nightlySync();
        long until = System.currentTimeMillis() + 5_000;
        while (bodies.isEmpty() && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }

        assertThat(bodies).isNotEmpty();
    }

    @Test
    void aThrottledRunIsRepeatedQuietlyAndTheDirectoryIsStoredOnTheRepeat() throws Exception {
        NovaPoshtaSyncService quick = TestSync.create(propsFor(server), warehouses, cities, settings, List.of(Duration.ofMillis(50), Duration.ofMillis(50)));
        answer = "{\"success\":false,\"data\":[],\"errors\":[\"To many requests\"]}";
        server.removeContext("/");
        AtomicInteger asked = new AtomicInteger();
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            boolean page = body.contains("\"getWarehouses\"");
            boolean throttled = page && asked.incrementAndGet() == 1;
            byte[] out = (throttled ? answer : "{\"data\":[{\"Ref\":\"w1\",\"CityRef\":\"c1\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });

        quick.sync();

        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), anyString());
        verify(settings, timeout(5_000)).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_SUMMARY), anyString());
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), anyString());
        assertThat(pages()).hasSize(2);
    }

    @Test
    void whenEveryRepeatIsThrottledTheErrorIsReportedOnceAfterTheLastOne() throws Exception {
        NovaPoshtaSyncService quick = TestSync.create(propsFor(server), warehouses, cities, settings, List.of(Duration.ofMillis(50), Duration.ofMillis(50)));
        answer = "{\"success\":false,\"data\":[],\"errors\":[\"To many requests\"]}";

        quick.sync();
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), anyString());

        verify(settings, timeout(5_000)).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), contains("To many requests"));
        assertThat(pages()).hasSize(3);
        verify(settings, never()).putSystem(eq(NovaPoshtaSyncStatus.LAST_SYNC_AT), anyString());
    }

    @Test
    void aBadAnswerIsNotRepeated() throws Exception {
        NovaPoshtaSyncService quick = TestSync.create(propsFor(server), warehouses, cities, settings, List.of(Duration.ofMillis(50)));
        answer = "{\"success\":false,\"data\":[],\"errors\":[\"API key expired\"]}";

        quick.sync();
        Thread.sleep(300);

        assertThat(pages()).hasSize(1);
        verify(settings).putSystem(eq(NovaPoshtaSyncStatus.LAST_ERROR), contains("API key expired"));
    }

    private static DeliveryProperties propsFor(HttpServer server) {
        DeliveryProperties props = new DeliveryProperties();
        props.getNovaposhta().setApiUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        return props;
    }
}
