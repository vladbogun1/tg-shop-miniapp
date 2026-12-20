package com.maxsolch.shop.marketplace.domain;

import com.maxsolch.shop.platform.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;

/**
 * The shop's seller account on a marketplace (V106): the login, the store it opens, the sync mode and the commission.
 * The password is kept encrypted ({@link CredentialCipher}); the buyers and raw API answers are not kept here.
 */
@Getter
@Entity
@Table(name = "marketplace_accounts")
public class MarketplaceAccount {

    public static final String ROZETKA = "ROZETKA";
    /** The marketplace's cut of the sale price, basis points: 1080 = 10.8 % (Rozetka's example tariff; check the category). */
    public static final int DEFAULT_COMMISSION_BP = 1080;
    static final int MAX_COMMISSION_BP = 5_000;
    static final int MAX_ERROR = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "channel", nullable = false, length = 16)
    private String channel;

    @Column(name = "username", length = 128)
    private String username;

    @Column(name = "password_enc", length = 512)
    private String passwordEnc;

    @Column(name = "market_id")
    private Long marketId;

    @Column(name = "market_title", length = 255)
    private String marketTitle;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 16)
    private MarketplaceMode mode = MarketplaceMode.OFF;

    @Column(name = "commission_bp", nullable = false)
    private int commissionBp = DEFAULT_COMMISSION_BP;

    @Column(name = "orders_cursor")
    private Instant ordersCursor;

    @Column(name = "last_check_at")
    private Instant lastCheckAt;

    @Column(name = "last_check_ok")
    private Boolean lastCheckOk;

    @Column(name = "last_error", length = MAX_ERROR)
    private String lastError;

    @Column(name = "last_poll_at")
    private Instant lastPollAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected MarketplaceAccount() {
    }

    public static MarketplaceAccount open(String channel) {
        MarketplaceAccount a = new MarketplaceAccount();
        a.channel = channel;
        return a;
    }

    public boolean connected() {
        return username != null && passwordEnc != null;
    }

    /**
     * A login checked against the marketplace. Another store than the one the account had refuses while
     * {@code hasListings}: the linked items belong to the old store.
     */
    public void connect(String newUsername, String newPasswordEnc, long newMarketId, String newMarketTitle,
                        boolean hasListings, Instant at) {
        if (marketId != null && marketId != newMarketId && hasListings) {
            throw new DomainException.Conflict(MarketplaceError.OTHER_MARKET, marketTitle);
        }
        if (marketId == null || marketId != newMarketId) {
            ordersCursor = null;
        }
        username = newUsername;
        passwordEnc = newPasswordEnc;
        marketId = newMarketId;
        marketTitle = newMarketTitle;
        recordCheck(true, null, at);
    }

    /** Forgets the login and stops every sync; links and the order journal stay. */
    public void disconnect() {
        username = null;
        passwordEnc = null;
        mode = MarketplaceMode.OFF;
    }

    public void switchTo(MarketplaceMode newMode, Instant now) {
        if (newMode != MarketplaceMode.OFF && !connected()) {
            throw new DomainException.Conflict(MarketplaceError.NOT_CONNECTED);
        }
        if (mode == MarketplaceMode.OFF && newMode != MarketplaceMode.OFF && ordersCursor == null) {
            // orders placed before the sync was first switched on are history, not work: the first poll starts now.
            // Switching OFF and on again keeps the old cursor, so the pause is read up (fine while read-only;
            // the import stage must decide whether a paused window is imported).
            ordersCursor = now;
        }
        mode = newMode;
    }

    public void changeCommission(int bp) {
        if (bp < 0 || bp > MAX_COMMISSION_BP) {
            throw new DomainException.BadRequest(MarketplaceError.BAD_COMMISSION, MAX_COMMISSION_BP / 100);
        }
        commissionBp = bp;
    }

    public void recordCheck(boolean ok, String error, Instant at) {
        lastCheckAt = at;
        lastCheckOk = ok;
        lastError = clip(error);
    }

    /** A poll finished; {@code cursor} is where the next one starts (it reads a little before it again). */
    public void polled(Instant cursor, Instant at) {
        if (cursor != null && (ordersCursor == null || cursor.isAfter(ordersCursor))) {
            ordersCursor = cursor;
        }
        lastPollAt = at;
        lastError = null;
    }

    public void pollFailed(String error, Instant at) {
        lastPollAt = at;
        lastError = clip(error);
    }

    private static String clip(String s) {
        return s == null || s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
    }
}
