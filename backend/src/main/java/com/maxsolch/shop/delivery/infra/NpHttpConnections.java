package com.maxsolch.shop.delivery.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.domain.NovaPoshtaGateway;
import com.maxsolch.shop.delivery.domain.NpConnections;
import com.maxsolch.shop.delivery.domain.NpTrackingPush;
import com.maxsolch.shop.platform.http.HttpClients;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One client per key ever used since the start: a handful, so they are never dropped. */
@Component
public class NpHttpConnections implements NpConnections {

    private final DeliveryProperties props;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final HttpClients clients;
    private final Map<String, NovaPoshtaApiClient> apis = new ConcurrentHashMap<>();
    private final Map<String, NpTrackingPushClient> pushes = new ConcurrentHashMap<>();

    public NpHttpConnections(DeliveryProperties props, ObjectMapper mapper, Clock clock, HttpClients clients) {
        this.props = props;
        this.mapper = mapper;
        this.clock = clock;
        this.clients = clients;
    }

    @Override
    public NovaPoshtaGateway api(String key) {
        return apis.computeIfAbsent(key == null ? "" : key,
                k -> new NovaPoshtaApiClient(props, mapper, clock, clients, k));
    }

    @Override
    public NpTrackingPush push(String key) {
        return pushes.computeIfAbsent(key == null ? "" : key,
                k -> new NpTrackingPushClient(props, mapper, clock, clients, k));
    }

    @Override
    public boolean dryRun() {
        return props.getNovaposhta().isDryRun();
    }

    @Override
    public String serverKey() {
        String k = props.getNovaposhta().getApiKey();
        return k == null || k.isBlank() ? null : k.trim();
    }
}
