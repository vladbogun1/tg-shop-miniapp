package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.CashierAccountRepository;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Whose monobank cashier to use — the one place that knows. A new payment page goes through {@link #forOrder};
 * everything about an existing invoice through {@link #of}, the cashier that issued it.
 */
@Service
public class Cashiers {

    /**
     * A cashier ready to work with: its token is already inside {@code api}.
     *
     * @param id       the seller it belongs to
     * @param taxCodes tax rate codes of its PRRO, for every receipt line
     * @param sealed   the token as stored, to notice that it was changed meanwhile; null = the server's or none
     */
    public record Cashier(String id, MonobankGateway api, List<Integer> taxCodes, @Nullable String sealed) {

        /** The shop's first cashier: its webhook address has no id in it. */
        boolean first() {
            return CashierAccount.isFirst(UuidUtil.toBytes(id));
        }

        boolean issued(PaymentInvoice inv) {
            return id.equals(idOf(inv));
        }
    }

    private final MonobankConnections connections;
    private final CashierAccountRepository accounts;
    private final CashierKeys keys;
    private final Sellers sellers;
    private final SettingsService settings;
    private final PaymentInvoiceRepository invoices;
    private final OrderLookup orders;

    Cashiers(MonobankConnections connections, CashierAccountRepository accounts, CashierKeys keys, Sellers sellers,
             SettingsService settings, PaymentInvoiceRepository invoices, OrderLookup orders) {
        this.connections = connections;
        this.accounts = accounts;
        this.keys = keys;
        this.sellers = sellers;
        this.settings = settings;
        this.invoices = invoices;
        this.orders = orders;
    }

    /**
     * The cashier that already holds money of the order: a rest paid elsewhere would make one sale two sellers' income
     * (the seller may have got its own cashier after the prepayment). Nothing paid yet: that of the order's seller.
     */
    public Cashier forOrder(Order order) {
        return keptMoney(order).stream().findFirst().map(this::of)
                .orElseGet(() -> forSeller(sellers.of(order.getSellerId()).id()));
    }

    /** Paid invoices behind the order's money, those of the orders merged into it or exchanged for it included. */
    List<PaymentInvoice> keptMoney(Order order) {
        return invoices.findKeptMoney(orders.moneySources(order.getId()));
    }

    /**
     * The seller's own cashier, or the first one when it has none. One whose token is gone stays its own and takes no
     * payments: its money must not land with another seller.
     */
    Cashier forSeller(String sellerId) {
        return accounts.findById(UuidUtil.toBytes(sellerId)).map(this::cashier).orElseGet(this::first);
    }

    public Cashier of(PaymentInvoice inv) {
        return byId(idOf(inv)).orElseGet(() -> new Cashier(idOf(inv), connections.api(null), List.of(), null));
    }

    /** By the id in a webhook's address; empty = there is no such cashier. */
    Optional<Cashier> byId(String id) {
        return accounts.findById(UuidUtil.toBytes(id)).map(this::cashier);
    }

    /** Is online payment possible at all. */
    public boolean anyEnabled() {
        return accounts.findAll().stream().anyMatch(a -> connections.api(keys.open(a)).isEnabled());
    }

    Cashier first() {
        return byId(UuidUtil.toString(CashierAccount.firstId())).orElseThrow(() -> new IllegalStateException("No first cashier"));
    }

    private Cashier cashier(CashierAccount a) {
        String codes = CashierAccount.isFirst(a.getSellerId())
                ? settings.getString(PaymentSettings.PAYMENT_FISCAL_TAX_CODES) : a.getTaxCodes();
        return new Cashier(UuidUtil.toString(a.getSellerId()), connections.api(keys.open(a)), FiscalTaxCodes.parse(codes),
                a.getSealedKey());
    }

    /** An invoice from before V118 was issued by the first one. */
    static String idOf(@Nullable PaymentInvoice inv) {
        return UuidUtil.toString(inv == null || inv.getSellerId() == null ? CashierAccount.firstId() : inv.getSellerId());
    }
}
