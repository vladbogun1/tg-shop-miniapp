package com.maxsolch.shop.marketing.domain;

/**
 * Where an ad link is put. The name is stored; {@code source}/{@code medium} go into the UTM marks. A Telegram post
 * opens the Mini App ({@code startapp=ad_<code>}), everything else the website.
 */
public enum AdPlacement {
    TIKTOK_PROMOTE("tiktok", "paid"),
    TIKTOK_ADS("tiktok", "paid"),
    TIKTOK_PROFILE("tiktok", "profile"),
    INSTAGRAM_ADS("instagram", "paid"),
    INSTAGRAM_PROFILE("instagram", "profile"),
    INSTAGRAM_STORY("instagram", "story"),
    TELEGRAM_POST("telegram", "post"),
    QR("offline", "qr"),
    OTHER("other", "referral");

    private final String source;
    private final String medium;

    AdPlacement(String source, String medium) {
        this.source = source;
        this.medium = medium;
    }

    public String source() {
        return source;
    }

    public String medium() {
        return medium;
    }

    public boolean opensMiniApp() {
        return this == TELEGRAM_POST;
    }
}
