package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.settings.app.SettingsService;

import static org.mockito.Mockito.mock;

/** The shop with a single cashier: everything goes through the given gateway. */
public final class OneCashier {

    private OneCashier() {
    }

    public static Cashiers of(MonobankGateway gateway) {
        return new Cashiers(new MonobankConnections() {
            @Override
            public MonobankGateway api(String token) {
                return gateway;
            }

            @Override
            public String serverToken() {
                return "token";
            }
        }, mock(SettingsService.class));
    }
}
