package com.maxsolch.shop.delivery.domain;

/**
 * Nova Poshta by API key. The only way to a {@link NovaPoshtaGateway}: whoever calls NP has to say whose key it is
 * ({@code NpAccounts} knows). «To many requests» and the REST token are kept per key.
 */
public interface NpConnections {

    /** {@code key} null = a cabinet without a key: {@link NovaPoshtaGateway#keyConfigured} is false, calls are refused. */
    NovaPoshtaGateway api(String key);

    NpTrackingPush push(String key);

    /** {@code NP_DRY_RUN}: the same for every cabinet. */
    boolean dryRun();

    /** {@code NOVAPOSHTA_API_KEY} of the server, or null. */
    String serverKey();
}
