package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.platform.cache.CacheSpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * The Rozetka token of an account, per instance. Rozetka gives a token for about a day and a second login does not
 * end the first one, so two instances each holding their own token is fine; losing it costs one login.
 */
@Configuration
class MarketplaceCaches {

    static final CacheSpec ROZETKA_TOKEN = new CacheSpec("rozetkaToken", 10, Duration.ofHours(20));

    @Bean
    CacheSpec rozetkaTokenCache() {
        return ROZETKA_TOKEN;
    }
}
