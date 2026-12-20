package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceError;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.infra.MarketplaceAccountRepository;
import com.maxsolch.shop.marketplace.infra.MarketplaceListingRepository;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/**
 * The database side of the account: short transactions around what {@link MarketplaceAccounts} learnt over HTTP.
 * The audit says what changed, never the password.
 */
@Service
public class MarketplaceAccountWrites {

    private final MarketplaceAccountRepository accounts;
    private final MarketplaceListingRepository listings;
    private final MarketplaceKeys keys;
    private final AdminAuditService audit;
    private final Clock clock;

    public MarketplaceAccountWrites(MarketplaceAccountRepository accounts, MarketplaceListingRepository listings,
                                    MarketplaceKeys keys, AdminAuditService audit, Clock clock) {
        this.accounts = accounts;
        this.listings = listings;
        this.keys = keys;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<MarketplaceAccount> find(String channel) {
        return accounts.findByChannel(channel);
    }

    public MarketplaceAccount require(String channel) {
        return find(channel).orElseThrow(() -> new DomainException.Conflict(MarketplaceError.NOT_CONNECTED));
    }

    /** Stores a login Rozetka has just accepted; the password is encrypted with the row id as associated data. */
    @Transactional
    public MarketplaceAccount connect(String channel, String username, String password, RozetkaGateway.Session session) {
        MarketplaceAccount account = accounts.findByChannel(channel)
                .orElseGet(() -> accounts.saveAndFlush(MarketplaceAccount.open(channel)));
        String enc = keys.require().encrypt(password, channel, account.getId());
        boolean hasListings = listings.existsByAccountId(account.getId());
        account.connect(username, enc, session.marketId(), session.marketTitle(), hasListings, clock.instant());
        audit.record("MARKETPLACE_CONNECT", "MARKETPLACE", channel,
                "вход в кабинет: " + username + ", магазин " + session.marketTitle() + " (" + session.marketId() + ")");
        return accounts.save(account);
    }

    @Transactional
    public MarketplaceAccount recordCheck(String channel, boolean ok, String error) {
        MarketplaceAccount account = require(channel);
        account.recordCheck(ok, error, clock.instant());
        return accounts.save(account);
    }

    @Transactional
    public MarketplaceAccount settings(String channel, MarketplaceMode mode, Integer commissionBp) {
        MarketplaceAccount account = require(channel);
        StringBuilder what = new StringBuilder();
        if (mode != null && mode != account.getMode()) {
            what.append("режим ").append(account.getMode()).append(" → ").append(mode).append("; ");
            account.switchTo(mode, clock.instant());
        }
        if (commissionBp != null && commissionBp != account.getCommissionBp()) {
            what.append("комиссия ").append(account.getCommissionBp() / 100.0).append(" % → ")
                    .append(commissionBp / 100.0).append(" %");
            account.changeCommission(commissionBp);
        }
        if (!what.isEmpty()) {
            audit.record("MARKETPLACE_SETTINGS", "MARKETPLACE", channel, what.toString().trim());
        }
        return accounts.save(account);
    }

    /** A poll read everything up to {@code cursor}; the mode is re-checked (the owner may have switched it off). */
    @Transactional
    public void polled(long accountId, java.time.Instant cursor) {
        accounts.findById(accountId).ifPresent(a -> a.polled(cursor, clock.instant()));
    }

    @Transactional
    public void pollFailed(long accountId, String error) {
        accounts.findById(accountId).ifPresent(a -> a.pollFailed(error, clock.instant()));
    }

    @Transactional
    public MarketplaceAccount disconnect(String channel) {
        MarketplaceAccount account = require(channel);
        account.disconnect();
        audit.record("MARKETPLACE_DISCONNECT", "MARKETPLACE", channel, "пароль кабинета удалён, синхронизация выключена");
        return accounts.save(account);
    }
}
