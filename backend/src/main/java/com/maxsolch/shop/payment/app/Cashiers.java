package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Whose monobank cashier to use — the one place that knows. A new payment page goes through {@link #forOrder};
 * everything about an existing invoice through {@link #of}, the cashier that issued it.
 */
@Service
public class Cashiers {

    /**
     * A cashier ready to work with: its token is already inside {@code api}.
     *
     * @param taxCodes tax rate codes of its PRRO, for every receipt line
     */
    public record Cashier(MonobankGateway api, List<Integer> taxCodes) {
    }

    private final MonobankConnections connections;
    private final SettingsService settings;

    Cashiers(MonobankConnections connections, SettingsService settings) {
        this.connections = connections;
        this.settings = settings;
    }

    public Cashier forOrder(Order order) {
        return first();
    }

    public Cashier of(PaymentInvoice inv) {
        return first();
    }

    /** Is online payment possible at all. */
    public boolean anyEnabled() {
        return first().api().isEnabled();
    }

    Cashier first() {
        return new Cashier(connections.api(connections.serverToken()),
                FiscalTaxCodes.parse(settings.getString(PaymentSettings.PAYMENT_FISCAL_TAX_CODES)));
    }
}
