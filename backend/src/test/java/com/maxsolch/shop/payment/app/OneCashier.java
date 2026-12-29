package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.infra.CashierAccountRepository;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.seller.OneSeller;
import com.maxsolch.shop.settings.app.SettingsService;
import org.mockito.quality.Strictness;

import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The shop with a single cashier: everything goes through the given gateway. */
public final class OneCashier {

    private OneCashier() {
    }

    public static Cashiers of(MonobankGateway gateway) {
        return of(gateway, mock(PaymentInvoiceRepository.class));
    }

    /** Invoices are saved as if nobody touched the token meanwhile. */
    static CashierInvoices saving(PaymentInvoiceRepository invoices) {
        CashierInvoices issued = mock(CashierInvoices.class, withSettings().strictness(Strictness.LENIENT));
        when(issued.save(any(), any())).thenAnswer(x -> {
            invoices.save(x.getArgument(1));
            return true;
        });
        return issued;
    }

    static Cashiers of(MonobankGateway gateway, PaymentInvoiceRepository invoices) {
        MonobankConnections connections = new MonobankConnections() {
            @Override
            public MonobankGateway api(String token) {
                return gateway;
            }

            @Override
            public String serverToken() {
                return "token";
            }
        };
        CashierAccount first = new CashierAccount();
        first.setSellerId(CashierAccount.firstId());
        first.setKeySource(CashierAccount.KEY_ENV);
        CashierAccountRepository rows = mock(CashierAccountRepository.class, withSettings().strictness(Strictness.LENIENT));
        when(rows.findById(any())).thenReturn(Optional.of(first));
        when(rows.findAll()).thenReturn(List.of(first));
        AppProperties props = new AppProperties();
        props.getSecurity().setJwtSecret(Base64.getEncoder().encodeToString(new byte[32]));
        return new Cashiers(connections, rows, new CashierKeys(connections, props), OneSeller.sellers(),
                mock(SettingsService.class), invoices, mock(OrderLookup.class));
    }
}
