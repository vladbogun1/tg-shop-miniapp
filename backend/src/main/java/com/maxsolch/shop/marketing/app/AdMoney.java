package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.analytics.app.AdminMetricsService;
import com.maxsolch.shop.analytics.domain.Buckets;
import com.maxsolch.shop.analytics.domain.MetricsFacts.OrderFact;
import com.maxsolch.shop.analytics.domain.MetricsPeriod;
import com.maxsolch.shop.analytics.domain.MetricsPeriod.Granularity;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.finance.app.OrderMargins;
import com.maxsolch.shop.finance.domain.MarginRows.OrderProfit;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyPointDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdMoneyReportDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdSpendDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdSpendInput;
import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.domain.AdSpend;
import com.maxsolch.shop.marketing.domain.MarketingError;
import com.maxsolch.shop.marketing.infra.AdLinkStore;
import com.maxsolch.shop.marketing.infra.AdSpendStore;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** The money of the ads: typed spend against revenue and profit of the orders. Only for admins with «Финансы». */
@Service
public class AdMoney {

    /** 10 million UAH a day is a typing mistake. */
    private static final long MAX_MINOR = 1_000_000_000L;
    private static final BigDecimal MAX_RATE = BigDecimal.valueOf(1000);

    private final AdLinks adLinks;
    private final AdLinkStore links;
    private final AdSpendStore spend;
    private final AdReport report;
    private final AdminMetricsService metrics;
    private final OrderMargins margins;
    private final CurrentActor actor;
    private final AdminAuditService audit;
    private final ShopZone zone;
    private final Clock clock;

    AdMoney(AdLinks adLinks, AdLinkStore links, AdSpendStore spend, AdReport report, AdminMetricsService metrics,
            OrderMargins margins, CurrentActor actor, AdminAuditService audit, ShopZone zone, Clock clock) {
        this.adLinks = adLinks;
        this.links = links;
        this.spend = spend;
        this.report = report;
        this.metrics = metrics;
        this.margins = margins;
        this.actor = actor;
        this.audit = audit;
        this.zone = zone;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdMoneyReportDto report(String token, String from, String to) {
        MetricsPeriod period = metrics.period(token, from, to);
        List<AdReport.AdOrder> brought = report.ordersOf(period);
        Map<Long, List<OrderFact>> orders = AdReport.byLink(brought);
        Map<String, OrderProfit> profits = margins.of(orders.values().stream().flatMap(List::stream)
                .filter(OrderFact::sold).map(OrderFact::id).toList());
        List<AdSpend> days = spend.between(period.from().atZone(zone.zone()).toLocalDate(),
                period.to().minusMillis(1).atZone(zone.zone()).toLocalDate());
        Map<Long, List<AdSpend>> daysByLink = days.stream().collect(Collectors.groupingBy(AdSpend::linkId));
        List<AdLink> all = links.all();
        Map<Long, String> codes = all.stream().collect(Collectors.toMap(AdLink::id, AdLink::code));
        List<AdMoneyDto> rows = all.stream().map(l -> row(l, orders.getOrDefault(l.id(), List.of()), profits,
                daysByLink.getOrDefault(l.id(), List.of()))).toList();
        return new AdMoneyReportDto(rows, days.stream().map(d -> new AdSpendDto(codes.get(d.linkId()), d.date(),
                d.amountMinor(), d.currency(), d.inputMinor(), d.fxRate())).toList(), series(period, brought, profits, days),
                spend.lastRate());
    }

    /** Orders stand on the day of their click, next to the spend that brought them; profit as in {@link #row}. */
    private List<AdMoneyPointDto> series(MetricsPeriod period, List<AdReport.AdOrder> orders,
                                         Map<String, OrderProfit> profits, List<AdSpend> days) {
        Granularity g = period.granularity() == Granularity.HOUR ? Granularity.DAY : period.granularity();
        Map<String, long[]> acc = new LinkedHashMap<>(); // revenue, profit, spend
        Buckets.keys(period.from(), period.to(), g, zone.zone()).forEach(k -> acc.put(k, new long[3]));
        for (AdReport.AdOrder o : orders) {
            OrderProfit p = profits.get(o.order().id());
            if (p != null) {
                long[] a = acc.computeIfAbsent(Buckets.key(o.clickedAt(), g, zone.zone()), k -> new long[3]);
                a[0] += p.revenue();
                a[1] += p.complete() ? p.profit() : 0;
            }
        }
        for (AdSpend d : days) {
            acc.computeIfAbsent(Buckets.key(d.date().atStartOfDay(zone.zone()).toInstant(), g, zone.zone()),
                    k -> new long[3])[2] += d.amountMinor();
        }
        return acc.entrySet().stream().map(e -> new AdMoneyPointDto(e.getKey(), e.getValue()[0], e.getValue()[1],
                e.getValue()[2])).toList();
    }

    private static AdMoneyDto row(AdLink link, List<OrderFact> orders, Map<String, OrderProfit> profits, List<AdSpend> days) {
        List<OrderProfit> own = orders.stream().map(o -> profits.get(o.id())).filter(Objects::nonNull).toList();
        List<OrderProfit> known = own.stream().filter(OrderProfit::complete).toList();
        return new AdMoneyDto(link.code(), own.stream().mapToLong(OrderProfit::revenue).sum(),
                known.stream().mapToLong(OrderProfit::profit).sum(), own.size() - known.size(),
                known.stream().anyMatch(OrderProfit::preliminary),
                days.isEmpty() ? null : days.stream().mapToLong(AdSpend::amountMinor).sum(), days.size());
    }

    /** Sets what the link cost on that day; typing the day again replaces the amount. */
    @Transactional
    public void put(String code, AdSpendInput in) {
        AdLink link = adLinks.get(code);
        LocalDate today = zone.today(clock);
        if (in.date() == null || in.date().isAfter(today) || in.date().isBefore(today.minusYears(1))) {
            throw new DomainException.BadRequest(MarketingError.SPEND_DATE_INVALID);
        }
        boolean dollars = AdSpend.USD.equals(in.currency());
        if (in.inputMinor() < 0 || in.inputMinor() > MAX_MINOR || (!dollars && !AdSpend.UAH.equals(in.currency()))) {
            throw new DomainException.BadRequest(MarketingError.SPEND_INVALID);
        }
        if (dollars && (in.fxRate() == null || in.fxRate().signum() <= 0 || in.fxRate().compareTo(MAX_RATE) > 0)) {
            throw new DomainException.BadRequest(MarketingError.RATE_REQUIRED);
        }
        AdSpend s = AdSpend.of(link.id(), in.date(), in.currency(), in.inputMinor(), in.fxRate());
        spend.put(s, actor.userId());
        audit.record("AD_SPEND", "AD_LINK", link.code(), "расход рекламы «" + link.name() + "» за " + s.date() + ": "
                + BigDecimal.valueOf(s.amountMinor(), 2) + " ₴");
    }

    @Transactional
    public void remove(String code, LocalDate date) {
        AdLink link = adLinks.get(code);
        if (spend.remove(link.id(), date)) {
            audit.record("AD_SPEND", "AD_LINK", link.code(), "расход рекламы «" + link.name() + "» за " + date + " удалён");
        }
    }
}
