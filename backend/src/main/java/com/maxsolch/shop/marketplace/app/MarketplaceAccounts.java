package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceError;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.domain.ShadowReview;
import com.maxsolch.shop.marketplace.infra.MarketplaceOrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * The Rozetka store as the owner manages it in the admin: sign in (the login is checked at Rozetka before it is
 * saved), check the sign-in, choose the mode and the commission, sign out. HTTP runs outside transactions; the writes are
 * {@link MarketplaceAccountWrites}.
 */
@Service
public class MarketplaceAccounts {

    public static final String CHANNEL = MarketplaceAccount.ROZETKA;

    /** The account as the admin screen shows it; no password, no token. */
    public record AccountView(boolean connected, @Nullable String username, @Nullable Long marketId, @Nullable String marketTitle,
                       MarketplaceMode mode, int commissionBp, @Nullable Instant lastCheckAt, @Nullable Boolean lastCheckOk,
                       @Nullable String lastError, @Nullable Instant lastPollAt, boolean masterKeySet, boolean httpEnabled,
                       long conflicts) {
    }

    private final MarketplaceAccountWrites writes;
    private final RozetkaGateway rozetka;
    private final RozetkaSessions sessions;
    private final MarketplaceKeys keys;
    private final MarketplaceOrderRepository orders;

    public MarketplaceAccounts(MarketplaceAccountWrites writes, RozetkaGateway rozetka, RozetkaSessions sessions,
                               MarketplaceKeys keys, MarketplaceOrderRepository orders) {
        this.writes = writes;
        this.rozetka = rozetka;
        this.sessions = sessions;
        this.keys = keys;
        this.orders = orders;
    }

    public AccountView view() {
        return writes.find(CHANNEL).map(this::view).orElseGet(() -> new AccountView(false, null, null, null,
                MarketplaceMode.OFF, MarketplaceAccount.DEFAULT_COMMISSION_BP, null, null, null, null,
                keys.keySet(), keys.httpEnabled(), 0));
    }

    /** Signs in at Rozetka with these credentials and, when that works, stores them. */
    public AccountView connect(String username, String password) {
        String user = username == null ? "" : username.trim();
        if (user.isEmpty() || password == null || password.isEmpty()) {
            throw new DomainException.BadRequest(MarketplaceError.CREDENTIALS_REQUIRED);
        }
        keys.require();
        RozetkaGateway.Session session = rozetka.login(user, password);
        MarketplaceAccount account = writes.connect(CHANNEL, user, password, session);
        sessions.forget(account.getId());
        return view(account);
    }

    /** Signs in again with the stored password (not the cached token): «Проверить вход». */
    public AccountView check() {
        MarketplaceAccount account = writes.require(CHANNEL);
        if (!account.connected()) {
            throw new DomainException.Conflict(MarketplaceError.NOT_CONNECTED);
        }
        sessions.forget(account.getId());
        try {
            sessions.call(account, token -> token);
            return view(writes.recordCheck(CHANNEL, true, null));
        } catch (DomainException e) {
            if (e.errorCode() == MarketplaceError.NO_MASTER_KEY || e.errorCode() == MarketplaceError.HTTP_DISABLED
                    || e.errorCode() == MarketplaceError.KEY_MISMATCH) {
                throw e;
            }
            return view(writes.recordCheck(CHANNEL, false, e.getMessage()));
        }
    }

    public AccountView settings(MarketplaceMode mode, Integer commissionBp) {
        return view(writes.settings(CHANNEL, mode, commissionBp));
    }

    public AccountView disconnect() {
        MarketplaceAccount account = writes.disconnect(CHANNEL);
        sessions.forget(account.getId());
        return view(account);
    }

    private AccountView view(MarketplaceAccount a) {
        return new AccountView(a.connected(), a.getUsername(), a.getMarketId(), a.getMarketTitle(), a.getMode(),
                a.getCommissionBp(), a.getLastCheckAt(), a.getLastCheckOk(), a.getLastError(), a.getLastPollAt(),
                keys.keySet(), keys.httpEnabled(), orders.countByAccountIdAndState(a.getId(), ShadowReview.CONFLICT));
    }
}
