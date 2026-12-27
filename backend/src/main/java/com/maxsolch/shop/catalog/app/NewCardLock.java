package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * New cards appear one at a time, whoever makes them — the product form or a supply: the second of two people making the same card
 * looks for it only after the first has made it, and finds it. Taken outside the transaction that creates the card.
 */
@Component
public class NewCardLock {

    private static final String NAME = "catalog:new-card";
    private static final Duration AT_MOST = Duration.ofMinutes(1);
    private static final Duration WAIT = Duration.ofSeconds(20);

    private final DbLocks locks;

    public NewCardLock(DbLocks locks) {
        this.locks = locks;
    }

    public DbLocks.Held take() {
        return locks.lockWaiting(NAME, AT_MOST, WAIT).orElseThrow(() -> new DomainException.Conflict(CatalogError.NEW_CARD_BUSY));
    }
}
