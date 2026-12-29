package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.MonobankConnections;
import com.maxsolch.shop.payment.domain.MonobankGateway;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.infra.CashierAccountRepository;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.staff.app.AdminStepUp;
import com.maxsolch.shop.staff.app.ClientInfo;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The monobank cashiers of the sellers in the settings. Where the shop's money goes is decided here, so a token is
 * set or erased only by the main admin with a fresh 2FA code; every main admin is told.
 */
@Service
public class CashierAdmin {

    private final CashierAccountRepository accounts;
    private final CashierKeys keys;
    private final MonobankConnections connections;
    private final PaymentInvoiceRepository invoices;
    private final CashierInvoices issued;
    private final Sellers sellers;
    private final AdminStepUp stepUp;
    private final AdminAuditService audit;
    private final Clock clock;

    CashierAdmin(CashierAccountRepository accounts, CashierKeys keys, MonobankConnections connections,
                 PaymentInvoiceRepository invoices, CashierInvoices issued, Sellers sellers, AdminStepUp stepUp, AdminAuditService audit,
                 Clock clock) {
        this.accounts = accounts;
        this.keys = keys;
        this.connections = connections;
        this.invoices = invoices;
        this.issued = issued;
        this.sellers = sellers;
        this.stepUp = stepUp;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param own       false = it has none, its orders are paid through the first one
     * @param server    the token is in the server's environment and is not changed here
     * @param keyTail   the last characters of the token; null = none in use
     * @param working   the token is there and opens
     * @param taxCodes  of its PRRO; for the first one they are in «Оплата и чеки»
     */
    public record CashierView(String sellerId, String sellerName, boolean own, boolean server, boolean first,
                              boolean working, @Nullable String keyTail, @Nullable String merchantName, String taxCodes) {
    }

    /** @param error what went wrong talking to monobank; null = the token works */
    public record CashierCheck(@Nullable String merchantName, @Nullable String error) {
    }

    public List<CashierView> list() {
        return sellers.all().stream().map(this::view).toList();
    }

    /** Asks the bank whose token it is, without changing anything. */
    public CashierCheck check(String sellerId) {
        CashierAccount a = require(sellers.require(sellerId));
        try {
            return new CashierCheck(connections.api(keys.open(a)).details().merchantName(), null);
        } catch (MonobankGateway.MonobankException e) {
            return new CashierCheck(null, e.getMessage());
        }
    }

    /** A new token: checked at the bank first, and only of the same merchant once the cashier issued an invoice. */
    public List<CashierView> setToken(String sellerId, String rawToken, String code, ClientInfo client) {
        Seller s = sellers.require(sellerId);
        String token = CashierKeys.entered(rawToken);
        accounts.findById(UuidUtil.toBytes(s.id())).ifPresent(CashierAdmin::requireOwnToken);
        stepUp.require(code, client, "токен кассы ФОП «" + s.name() + "»");
        MonobankGateway.MerchantDetails merchant = merchantOf(token);
        requireFree(s, merchant.merchantId());
        issued.changeToken(UuidUtil.toBytes(s.id()), () -> fresh(s), a -> {
            requireSameMerchant(a, merchant);
            keys.seal(a, token);
            a.setMerchantId(merchant.merchantId());
            a.setMerchantName(merchant.merchantName());
            accounts.save(a);
        });
        record("CASHIER_TOKEN", s, "касса ФОП «" + s.name() + "»: новый токен monobank …" + CashierKeys.tail(token) + ", мерчант «"
                + merchant.merchantName() + "»");
        return list();
    }

    /** With invoices behind it the cashier stays, without a token: its orders wait for one instead of paying another. */
    public List<CashierView> eraseToken(String sellerId, String code, ClientInfo client) {
        Seller s = sellers.require(sellerId);
        requireErasable(require(s));
        stepUp.require(code, client, "удаление токена кассы ФОП «" + s.name() + "»");
        issued.changeToken(UuidUtil.toBytes(s.id()), () -> require(s), a -> {
            requireErasable(a);
            if (invoices.existsBySellerId(a.getSellerId())) {
                CashierKeys.erase(a);
                accounts.save(a);
            } else {
                accounts.delete(a);
            }
        });
        record("CASHIER_ERASE", s, "касса ФОП «" + s.name() + "»: токен monobank стёрт");
        return list();
    }

    public List<CashierView> setTaxCodes(String sellerId, String raw) {
        Seller s = sellers.require(sellerId);
        CashierAccount a = require(s);
        if (CashierAccount.isFirst(a.getSellerId())) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_IS_SERVER);
        }
        String codes = PaymentSettings.taxCodes("Коды налоговых ставок", raw == null ? "" : raw.trim());
        if (codes.length() > 64) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_TAX_CODES_LONG);
        }
        a.setTaxCodes(codes);
        accounts.save(a);
        audit.record("CASHIER_TAX_CODES", "SETTINGS", s.id(), "касса ФОП «" + s.name() + "»: коды ставок «" + codes + "»");
        return list();
    }

    private void requireErasable(CashierAccount a) {
        requireOwnToken(a);
        if (invoices.existsUnfinished(a.getSellerId(), clock.instant())) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_HAS_OPEN_INVOICES);
        }
    }

    private static void requireOwnToken(CashierAccount a) {
        if (CashierAccount.KEY_ENV.equals(a.getKeySource())) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_IS_SERVER);
        }
    }

    private CashierView view(Seller s) {
        CashierAccount a = accounts.findById(UuidUtil.toBytes(s.id())).orElse(null);
        if (a == null) {
            return new CashierView(s.id(), s.name(), false, false, false, false, null, null, "");
        }
        return new CashierView(s.id(), s.name(), true, CashierAccount.KEY_ENV.equals(a.getKeySource()),
                CashierAccount.isFirst(a.getSellerId()), keys.open(a) != null, keys.tail(a), a.getMerchantName(),
                a.getTaxCodes());
    }

    private CashierAccount require(Seller s) {
        return accounts.findById(UuidUtil.toBytes(s.id()))
                .orElseThrow(() -> new DomainException.BadRequest(PaymentError.CASHIER_NONE));
    }

    private CashierAccount fresh(Seller s) {
        CashierAccount a = new CashierAccount();
        a.setSellerId(UuidUtil.toBytes(s.id()));
        a.setKeySource(CashierAccount.KEY_NONE);
        a.setCreatedAt(Instant.now(clock));
        return a;
    }

    private MonobankGateway.MerchantDetails merchantOf(String token) {
        try {
            MonobankGateway.MerchantDetails d = connections.api(token).details();
            if (d == null || d.merchantId() == null || d.merchantId().isBlank()) {
                throw new DomainException.BadRequest(PaymentError.CASHIER_TOKEN_REFUSED, "банк не назвал мерчанта");
            }
            return d;
        } catch (MonobankGateway.MonobankException e) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_TOKEN_REFUSED, e.getMessage());
        }
    }

    private void requireSameMerchant(CashierAccount a, MonobankGateway.MerchantDetails now) {
        if (invoices.existsBySellerId(a.getSellerId()) && !now.merchantId().equals(a.getMerchantId())) {
            throw new DomainException.BadRequest(PaymentError.CASHIER_OTHER_MERCHANT, a.getMerchantName());
        }
    }

    /** The same merchant behind two sellers: the turnover of one would be counted to the other. */
    private void requireFree(Seller s, String merchantId) {
        for (Seller other : sellers.all()) {
            CashierAccount a = accounts.findById(UuidUtil.toBytes(other.id())).orElse(null);
            if (a != null && !other.id().equals(s.id()) && Objects.equals(merchantId, merchantId(a))) {
                throw new DomainException.BadRequest(PaymentError.CASHIER_TAKEN, other.name());
            }
        }
    }

    /** The server's one is not written down: the bank is asked. */
    @Nullable
    private String merchantId(CashierAccount a) {
        if (!CashierAccount.KEY_ENV.equals(a.getKeySource())) {
            return a.getMerchantId();
        }
        String token = keys.open(a);
        return token == null ? null : merchantOf(token).merchantId();
    }

    private void record(String action, Seller s, String text) {
        audit.record(action, "SETTINGS", s.id(), text);
        stepUp.tellOwners("🔐 " + text);
    }
}
