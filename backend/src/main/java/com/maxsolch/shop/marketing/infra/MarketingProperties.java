package com.maxsolch.shop.marketing.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** What the marketing module reads of {@code app.*}: where the links lead and the TikTok Events API. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app")
public class MarketingProperties {

    private Site site = new Site();
    private Telegram telegram = new Telegram();
    private Marketing marketing = new Marketing();

    @Getter
    @Setter
    public static class Site {
        private String baseUrl;
    }

    @Getter
    @Setter
    public static class Telegram {
        private String botUsername;
    }

    @Getter
    @Setter
    public static class Marketing {
        private Tiktok tiktok = new Tiktok();
    }

    /** Off unless switched on AND given both keys: nothing is asked from visitors, stored or sent. */
    @Getter
    @Setter
    public static class Tiktok {
        private boolean enabled = false;
        private String pixelId;
        private String accessToken;
        /** Set only while checking in Events Manager → Test events. */
        private String testEventCode;
        private String apiUrl = "https://business-api.tiktok.com/open_api/v1.3/event/track/";

        public boolean active() {
            return enabled && pixelId != null && !pixelId.isBlank() && accessToken != null && !accessToken.isBlank();
        }
    }
}
