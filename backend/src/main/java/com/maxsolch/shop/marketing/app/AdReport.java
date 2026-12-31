package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.analytics.app.AdminMetricsService;
import com.maxsolch.shop.analytics.app.MetricsFactsLoader;
import com.maxsolch.shop.analytics.domain.Buckets;
import com.maxsolch.shop.analytics.domain.MetricsFacts.OrderFact;
import com.maxsolch.shop.analytics.domain.MetricsPeriod;
import com.maxsolch.shop.marketing.app.AdDtos.AdOrderDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdOrderMarkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdPointDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdReportDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdRowDto;
import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.infra.AdLinkStore;
import com.maxsolch.shop.marketing.infra.AdTouchStore;
import com.maxsolch.shop.marketing.infra.MarketingOutboxStore;
import com.maxsolch.shop.marketing.infra.OrderAttributionStore;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Visits and orders per ad, without money. A period is cut by the date of the click, so spend and its result stand next
 * to each other; "sale" is the shop-wide definition of the metrics ({@link OrderFact#sold()}).
 */
@Service
public class AdReport {

    /** An order and the click that brought it. */
    record AdOrder(long linkId, Instant clickedAt, OrderFact order) {
    }

    private final AdLinkStore links;
    private final AdTouchStore touches;
    private final OrderAttributionStore attributions;
    private final MarketingOutboxStore outbox;
    private final AdEventQueue events;
    private final MetricsFactsLoader facts;
    private final AdminMetricsService metrics;
    private final AdLinks adLinks;
    private final ShopZone zone;

    AdReport(AdLinkStore links, AdTouchStore touches, OrderAttributionStore attributions, MarketingOutboxStore outbox,
             AdEventQueue events, MetricsFactsLoader facts, AdminMetricsService metrics, AdLinks adLinks, ShopZone zone) {
        this.links = links;
        this.touches = touches;
        this.attributions = attributions;
        this.outbox = outbox;
        this.events = events;
        this.facts = facts;
        this.metrics = metrics;
        this.adLinks = adLinks;
        this.zone = zone;
    }

    @Transactional(readOnly = true)
    public AdReportDto report(String token, String from, String to) {
        MetricsPeriod period = metrics.period(token, from, to);
        Map<Long, AdTouchStore.ClickTotals> funnels = touches.funnels(period.from(), period.to());
        List<AdOrder> brought = ordersOf(period);
        Map<Long, List<OrderFact>> orders = byLink(brought);
        List<AdRowDto> rows = links.all().stream().map(l -> {
            AdTouchStore.ClickTotals f = funnels.getOrDefault(l.id(), new AdTouchStore.ClickTotals(l.id(), 0, 0, 0));
            List<OrderFact> own = orders.getOrDefault(l.id(), List.of());
            return new AdRowDto(l.code(), f.clicks(), f.signedIn(), f.checkouts(), own.size(),
                    (int) own.stream().filter(OrderFact::sold).count());
        }).toList();
        MarketingOutboxStore.Health health = outbox.health();
        return new AdReportDto(period.from().atZone(zone.zone()).toLocalDate(),
                period.to().minusMillis(1).atZone(zone.zone()).toLocalDate(), rows, period.granularity().name(),
                series(period, brought), events.active(), health.waiting(), health.failed());
    }

    private List<AdPointDto> series(MetricsPeriod period, List<AdOrder> orders) {
        Map<String, int[]> acc = new LinkedHashMap<>(); // clicks, orders, sales
        Buckets.keys(period.from(), period.to(), period.granularity(), zone.zone()).forEach(k -> acc.put(k, new int[3]));
        for (AdTouchStore.HourClicks h : touches.hourly(period.from(), period.to())) {
            acc.computeIfAbsent(Buckets.key(h.first(), period.granularity(), zone.zone()), k -> new int[3])[0] += h.clicks();
        }
        for (AdOrder o : orders) {
            int[] a = acc.computeIfAbsent(Buckets.key(o.clickedAt(), period.granularity(), zone.zone()), k -> new int[3]);
            a[1]++;
            a[2] += o.order().sold() ? 1 : 0;
        }
        return acc.entrySet().stream()
                .map(e -> new AdPointDto(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2])).toList();
    }

    /** The orders of the clicks in the period; one merged into another is left out, its target stands for it. */
    List<AdOrder> ordersOf(MetricsPeriod period) {
        Map<String, OrderFact> byId = factsById();
        return attributions.clickedIn(period.from(), period.to()).stream()
                .map(a -> new AdOrder(a.linkId(), a.clickedAt(), byId.get(UuidUtil.toString(a.orderId()))))
                .filter(o -> o.order() != null && !"MERGED".equals(o.order().rejectReasonCode()))
                .toList();
    }

    static Map<Long, List<OrderFact>> byLink(List<AdOrder> orders) {
        return orders.stream().collect(Collectors.groupingBy(AdOrder::linkId,
                Collectors.mapping(AdOrder::order, Collectors.toList())));
    }

    @Transactional(readOnly = true)
    public List<AdOrderDto> orders(String code, String token, String from, String to) {
        MetricsPeriod period = metrics.period(token, from, to);
        AdLink link = adLinks.get(code);
        Map<String, OrderFact> byId = factsById();
        return attributions.clickedIn(period.from(), period.to()).stream().filter(a -> a.linkId() == link.id()).map(a -> {
            OrderFact o = byId.get(UuidUtil.toString(a.orderId()));
            return o == null || "MERGED".equals(o.rejectReasonCode()) ? null
                    : new AdOrderDto(o.id(), o.status().name(), o.sold(), o.totalMinor(), a.orderedAt(), a.clickedAt());
        }).filter(Objects::nonNull).toList();
    }

    /** Marks of the given orders for the board; unmarked orders are absent. */
    @Transactional(readOnly = true)
    public List<AdOrderMarkDto> marks(List<String> orderIds) {
        Map<Long, AdLink> byId = links.all().stream().collect(Collectors.toMap(AdLink::id, Function.identity()));
        return attributions.ofOrders(orderIds.stream().map(UuidUtil::toBytes).toList()).stream().map(a -> {
            AdLink l = byId.get(a.linkId());
            return new AdOrderMarkDto(UuidUtil.toString(a.orderId()), l.code(), l.name(), l.placement(), a.clickedAt());
        }).toList();
    }

    private Map<String, OrderFact> factsById() {
        return facts.load().orders().stream().collect(Collectors.toMap(OrderFact::id, Function.identity()));
    }
}
