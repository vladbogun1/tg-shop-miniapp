package com.maxsolch.shop.payment.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.platform.http.HttpClientSettings;
import com.maxsolch.shop.platform.http.HttpClients;
import com.maxsolch.shop.platform.http.ResilientHttp;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * One HTTP client for every cashier: 5 s to connect, 15 s per request, no retries by default — the customer waits on
 * these calls, and a repeat would double the worst case. {@code app.http.clients.monobank.max-retries} turns on
 * bounded retries of the GET calls; a POST (create invoice, refund, remove) is never repeated.
 */
@Component
public class MonobankHttpConnections implements MonobankConnections {

    static final String CLIENT_NAME = "monobank";

    private final PaymentProperties props;
    private final ObjectMapper mapper;
    private final ResilientHttp http;

    public MonobankHttpConnections(PaymentProperties props, ObjectMapper mapper, HttpClients clients) {
        this.props = props;
        this.mapper = mapper;
        this.http = clients.create(HttpClientSettings.defaults(CLIENT_NAME)
                .withTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(15)));
    }

    @Override
    public MonobankGateway api(String token) {
        return new MonobankClient(props.getPayment().getMonobank().getApiUrl(), token, mapper, http);
    }

    @Override
    public String serverToken() {
        PaymentProperties.Monobank cfg = props.getPayment().getMonobank();
        return cfg.isEnabled() ? cfg.getToken().trim() : null;
    }
}
