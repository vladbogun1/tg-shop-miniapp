package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.infra.MarketplaceAccountRepository;
import com.maxsolch.shop.marketplace.infra.MarketplaceProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Reads the orders of every store that is not OFF into the shadow journal. Rozetka has no webhooks, so this is a
 * poll: orders changed since the cursor (minus an overlap), all pages, each page in its own transaction; the cursor
 * moves to the start of the run only when every page is in. A failure leaves the cursor where it was: the next run
 * reads the same window again, which the snapshot hash makes harmless.
 *
 * <p>Does nothing at all on a server without {@code ROZETKA_HTTP_ENABLED} or {@code MARKETPLACE_MASTER_KEY}: a stand
 * running on a copy of the production database stays silent even though the copied account says SHADOW.
 */
@Slf4j
@Service
public class ShadowOrderPoll {

    /** A run stops here and goes on next time (20 orders a page). */
    static final int MAX_PAGES = 50;

    private final MarketplaceAccountRepository accounts;
    private final MarketplaceAccountWrites accountWrites;
    private final ShadowOrderWrites writes;
    private final RozetkaSessions sessions;
    private final RozetkaGateway rozetka;
    private final MarketplaceKeys keys;
    private final MarketplaceProperties props;
    private final ShopZone zone;
    private final Clock clock;

    public ShadowOrderPoll(MarketplaceAccountRepository accounts, MarketplaceAccountWrites accountWrites,
                           ShadowOrderWrites writes, RozetkaSessions sessions, RozetkaGateway rozetka,
                           MarketplaceKeys keys, MarketplaceProperties props, ShopZone zone, Clock clock) {
        this.accounts = accounts;
        this.accountWrites = accountWrites;
        this.writes = writes;
        this.sessions = sessions;
        this.rozetka = rozetka;
        this.keys = keys;
        this.props = props;
        this.zone = zone;
        this.clock = clock;
    }

    public void pollAll() {
        if (!keys.httpEnabled() || !keys.keySet()) {
            return;
        }
        for (MarketplaceAccount account : accounts.findByModeNot(MarketplaceMode.OFF)) {
            if (account.connected()) {
                poll(account);
            }
        }
    }

    void poll(MarketplaceAccount account) {
        Instant start = clock.instant();
        Duration overlap = Duration.ofMinutes(Math.max(1, props.getRozetka().getPollOverlapMinutes()));
        Instant cursor = account.getOrdersCursor() == null ? start : account.getOrdersCursor();
        LocalDateTime from = LocalDateTime.ofInstant(cursor.minus(overlap), zone.zone());
        try {
            int changed = 0;
            int pageCount = 1;
            for (int page = 1; page <= pageCount && page <= MAX_PAGES; page++) {
                int n = page;
                RozetkaGateway.Chunk<RozetkaGateway.Order> rows = sessions.call(account, t -> rozetka.orders(t, from, n));
                pageCount = rows.pageCount();
                changed += writes.apply(account.getId(), rows.rows());
            }
            if (pageCount > MAX_PAGES) {
                // the cursor stays: the next run reads the same window again and gets further
                accountWrites.pollFailed(account.getId(), "заказов больше " + MAX_PAGES + " страниц, дочитаю в следующий раз");
                return;
            }
            accountWrites.polled(account.getId(), start);
            if (changed > 0) {
                log.info("rozetka shadow poll: {} orders new or changed", changed);
            }
        } catch (DomainException e) {
            log.warn("rozetka shadow poll failed: {}", e.getMessage());
            accountWrites.pollFailed(account.getId(), e.getMessage());
        } catch (RuntimeException e) {
            // a bug or a database failure: the cursor stays, the admin sees that the poll stopped
            log.warn("rozetka shadow poll crashed", e);
            accountWrites.pollFailed(account.getId(), "внутренняя ошибка опроса: " + e.getClass().getSimpleName());
        }
    }
}
