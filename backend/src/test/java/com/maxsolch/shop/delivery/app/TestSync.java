package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.infra.NovaPoshtaCityRepository;
import com.maxsolch.shop.delivery.infra.NovaPoshtaHttpClient;
import com.maxsolch.shop.delivery.infra.NovaPoshtaWarehouseRepository;
import com.maxsolch.shop.delivery.infra.DeliveryProperties;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.HttpClientsProperties;
import com.maxsolch.shop.settings.app.SettingsService;

import java.time.Clock;

/** Builds the sync service for tests in one place (the wiring changes when the module is moved). */
final class TestSync {

    private TestSync() {
    }

    static NovaPoshtaSyncService create(DeliveryProperties props, NovaPoshtaWarehouseRepository warehouses,
                                        NovaPoshtaCityRepository cities, SettingsService settings) {
        return create(props, warehouses, cities, settings, Clock.systemUTC());
    }

    static NovaPoshtaSyncService create(DeliveryProperties props, NovaPoshtaWarehouseRepository warehouses,
                                        NovaPoshtaCityRepository cities, SettingsService settings, Clock clock) {
        return create(props, warehouses, cities, settings, clock,
                java.util.List.of(java.time.Duration.ofMinutes(10), java.time.Duration.ofMinutes(30),
                        java.time.Duration.ofMinutes(60)));
    }

    static NovaPoshtaSyncService create(DeliveryProperties props, NovaPoshtaWarehouseRepository warehouses,
                                        NovaPoshtaCityRepository cities, SettingsService settings,
                                        java.util.List<java.time.Duration> retryDelays) {
        return create(props, warehouses, cities, settings, Clock.systemUTC(), retryDelays);
    }

    private static NovaPoshtaSyncService create(DeliveryProperties props, NovaPoshtaWarehouseRepository warehouses,
                                                NovaPoshtaCityRepository cities, SettingsService settings, Clock clock,
                                                java.util.List<java.time.Duration> retryDelays) {
        NovaPoshtaHttpClient api = new NovaPoshtaHttpClient(props, new ObjectMapper(),
                new HttpClients(new HttpClientsProperties()));
        ObjectMapper json = new ObjectMapper();
        NovaPoshtaSenderService sender = new NovaPoshtaSenderService(null, settings, warehouses, cities, json, clock);
        return new NovaPoshtaSyncService(api, warehouses, new NovaPoshtaUpsertService(cities, warehouses), settings,
                clock, new com.maxsolch.shop.platform.jobs.Workers(), new NpAlerts(settings, clock), sender,
                retryDelays);
    }
}
