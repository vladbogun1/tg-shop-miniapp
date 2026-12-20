package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceError;
import com.maxsolch.shop.marketplace.domain.MarketplaceException;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.platform.cache.CacheConfig;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.function.Function;

/**
 * A Rozetka call on behalf of an account: the cached token, or a login with the stored password. A refused token is
 * dropped and the call repeated once after a fresh login. Runs outside transactions (it is HTTP).
 */
@Component
public class RozetkaSessions {

    private final RozetkaGateway rozetka;
    private final MarketplaceKeys keys;
    private final Cache tokens;

    public RozetkaSessions(RozetkaGateway rozetka, MarketplaceKeys keys, CacheManager caches) {
        this.rozetka = rozetka;
        this.keys = keys;
        this.tokens = CacheConfig.require(caches, MarketplaceCaches.ROZETKA_TOKEN.name());
    }

    public <T> T call(MarketplaceAccount account, Function<String, T> work) {
        try {
            return work.apply(token(account));
        } catch (DomainException e) {
            if (!MarketplaceException.tokenExpired(e)) {
                throw e;
            }
            forget(account.getId());
            return work.apply(token(account));
        }
    }

    public void forget(long accountId) {
        tokens.evict(accountId);
    }

    private String token(MarketplaceAccount account) {
        if (!account.connected()) {
            throw new DomainException.Conflict(MarketplaceError.NOT_CONNECTED);
        }
        return CacheConfig.load(tokens, account.getId(), () -> {
            String password;
            try {
                password = keys.require().decrypt(account.getPasswordEnc(), account.getChannel(), account.getId());
            } catch (IllegalStateException e) {
                throw MarketplaceException.keyMismatch();
            }
            return rozetka.login(account.getUsername(), password).token();
        });
    }
}
