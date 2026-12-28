package com.maxsolch.shop.delivery.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.domain.NovaPoshtaGateway;
import com.maxsolch.shop.delivery.domain.NpConnections;
import com.maxsolch.shop.delivery.domain.NpTrackingPush;
import com.maxsolch.shop.platform.cache.CacheConfig;
import com.maxsolch.shop.platform.cache.CacheSpec;
import com.maxsolch.shop.platform.http.HttpClients;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * One client per key, kept in memory: it carries the key's own pause after «To many requests» and its webhook token.
 * Losing it costs one early call or one extra sign-in.
 */
@Component
public class NpHttpConnections implements NpConnections {

    private static final String API_CLIENTS = "npApiClients";
    private static final String PUSH_CLIENTS = "npPushClients";

    @Configuration
    static class Caches {

        @Bean
        CacheSpec npApiClientsCache() {
            return new CacheSpec(API_CLIENTS, 50, Duration.ofHours(24));
        }

        @Bean
        CacheSpec npPushClientsCache() {
            return new CacheSpec(PUSH_CLIENTS, 50, Duration.ofHours(24));
        }
    }

    private final DeliveryProperties props;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final HttpClients clients;
    private final Cache apis;
    private final Cache pushes;

    public NpHttpConnections(DeliveryProperties props, ObjectMapper mapper, Clock clock, HttpClients clients,
                             CacheManager caches) {
        this.props = props;
        this.mapper = mapper;
        this.clock = clock;
        this.clients = clients;
        this.apis = CacheConfig.require(caches, API_CLIENTS);
        this.pushes = CacheConfig.require(caches, PUSH_CLIENTS);
    }

    @Override
    public NovaPoshtaGateway api(String key) {
        String k = key == null ? "" : key;
        return CacheConfig.load(apis, k, () -> new NovaPoshtaApiClient(props, mapper, clock, clients, k));
    }

    @Override
    public NpTrackingPush push(String key) {
        String k = key == null ? "" : key;
        return CacheConfig.load(pushes, k, () -> new NpTrackingPushClient(props, mapper, clock, clients, k));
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
