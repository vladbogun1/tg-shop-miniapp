package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.marketing.domain.AdPlacement;
import com.maxsolch.shop.marketing.domain.AdTarget;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What the «Реклама» section and the public visit endpoint exchange. */
public final class AdDtos {

    private AdDtos() {
    }

    /** {@code url} is null for the system link and when the shop's address or bot is not configured. */
    public record AdLinkDto(String code, String name, AdPlacement placement, AdTarget target, String targetId,
                            String targetTitle, String targetQuery, String locale, String url, boolean system,
                            boolean archived, Instant createdAt) {
    }

    /** {@code requestId}: random per opened form, so a double tap creates one link. */
    public record AdLinkCreate(String requestId, String name, AdPlacement placement, AdTarget target, String targetId,
                               String targetQuery, String locale) {
    }

    /** Null = leave as is. */
    public record AdLinkPatch(String name, Boolean archived) {
    }

    /** One link in a period, by the date of the click. */
    public record AdRowDto(String code, int clicks, int signedIn, int checkouts, int orders, int sales) {
    }

    /** All links together in one bucket (hour, day or week), by the moment of the click. */
    public record AdPointDto(String bucket, int clicks, int orders, int sales) {
    }

    /**
     * {@code tiktokEvents}: whether purchases are sent to TikTok; {@code series} adds up to {@code rows},
     * {@code granularity} (HOUR, DAY, WEEK) is the size of its buckets.
     */
    public record AdReportDto(LocalDate from, LocalDate to, List<AdRowDto> rows, String granularity,
                              List<AdPointDto> series, boolean tiktokEvents, long eventsWaiting, long eventsFailed) {
    }

    /**
     * Money of one link in a period. {@code profitMinor} covers only orders whose cost of goods is known
     * ({@code unknownCost} counts the rest); {@code spendMinor} is null when nobody typed any spend.
     */
    public record AdMoneyDto(String code, long revenueMinor, long profitMinor, int unknownCost, boolean preliminary,
                             Long spendMinor, int spendDays) {
    }

    public record AdSpendDto(String code, LocalDate date, long amountMinor, String currency, long inputMinor,
                             BigDecimal fxRate) {
    }

    /** Money of all links together; spend is typed per day, so a bucket is a day or a week, never an hour. */
    public record AdMoneyPointDto(String bucket, long revenueMinor, long profitMinor, long spendMinor) {
    }

    /** {@code lastRate}: hryvnias per dollar typed last time, offered as the default; {@code series} adds up to {@code rows}. */
    public record AdMoneyReportDto(List<AdMoneyDto> rows, List<AdSpendDto> spend, List<AdMoneyPointDto> series,
                                   BigDecimal lastRate) {
    }

    /** {@code currency}: UAH or USD; {@code fxRate} only for USD. */
    public record AdSpendInput(LocalDate date, String currency, long inputMinor, BigDecimal fxRate) {
    }

    public record AdOrderDto(String orderId, String status, boolean sale, long totalMinor, Instant orderedAt,
                             Instant clickedAt) {
    }

    /** The mark on an order card. */
    public record AdOrderMarkDto(String orderId, String code, String name, AdPlacement placement, Instant clickedAt) {
    }

    /**
     * A page opened from an ad. {@code previous}: the visit this browser already has;
     * {@code refused}: this browser has said no to TikTok before.
     */
    public record AdTouchOpen(String code, String ttclid, String source, String path, String previous, Boolean refused) {
    }

    /** {@code touchId} is null when this is not an ad visit; {@code events}: TikTok may be told what happens next. */
    public record AdTouchDto(String touchId, boolean events, AdTarget target, String targetId) {
    }

    /** The answer about TikTok and the visits of this browser; without {@code refused} it only asks for the current one. */
    public record AdChoiceInput(Boolean refused, List<String> touchIds) {
    }

    /** {@code account}: somebody is signed in, and the answer is kept for them on every device. */
    public record AdChoiceDto(boolean refused, boolean account) {
    }

    /**
     * What happened next in the visit; every field is optional. An empty body only ties the visit to the signed-in
     * customer. {@code event}: VIEW or CART with {@code productId}. {@code orderId}: the order just placed in this
     * browser without signing in.
     */
    public record AdTouchUpdate(String loginId, Boolean checkout, Boolean consent, String event, String productId,
                                String orderId) {
    }
}
