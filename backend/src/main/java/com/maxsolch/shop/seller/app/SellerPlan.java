package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.MoneyFormat;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.seller.domain.SellerPick;
import com.maxsolch.shop.seller.domain.SellerRule;
import com.maxsolch.shop.seller.domain.SellerYear;
import com.maxsolch.shop.seller.infra.SellerStore;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The rule and where every seller stands this year: read by the choice, the admin screen and the limit watch. */
@Component
class SellerPlan {

    static final String RULE = "seller.rule";
    static final String RESERVE = "seller.reserveMinor";

    /**
     * @param leftMinor what is left of the limit with the open orders counted in; null = no limit entered
     * @param notReady  why it cannot take new orders under the rule asked about; null = it can
     */
    record Standing(Seller seller, SellerYear year, SellerTurnover.Flow money, @Nullable Long leftMinor,
                    @Nullable String notReady) {
    }

    private final SellerStore store;
    private final SettingsService settings;
    private final SellerTurnover turnover;
    private final List<SellerReadiness> readiness;
    private final ShopZone zone;
    private final Clock clock;

    SellerPlan(SellerStore store, SettingsService settings, SellerTurnover turnover, List<SellerReadiness> readiness,
               ShopZone zone, Clock clock) {
        this.store = store;
        this.settings = settings;
        this.turnover = turnover;
        this.readiness = readiness;
        this.zone = zone;
        this.clock = clock;
    }

    SellerRule rule() {
        return settings.system(RULE).filter(SellerRule.TURNOVER.name()::equals).map(SellerRule::valueOf)
                .orElse(SellerRule.FIXED);
    }

    /** Kept free of every limit: a fee, a refund booked later, a sale past the shop. */
    long reserveMinor() {
        return settings.system(RESERVE).filter(v -> v.matches("\\d{1,15}")).map(Long::parseLong).orElse(0L);
    }

    int year() {
        return zone.today(clock).getYear();
    }

    boolean hadLimitLastYear(String sellerId) {
        return store.years(year() - 1).getOrDefault(sellerId, SellerYear.EMPTY).limitMinor() != null;
    }

    List<Standing> standings(SellerRule rule) {
        Map<String, SellerYear> years = store.years(year());
        Map<String, SellerTurnover.Flow> money = turnover.of(year());
        List<Standing> out = new ArrayList<>();
        for (Seller s : store.all()) {
            SellerYear y = years.getOrDefault(s.id(), SellerYear.EMPTY);
            SellerTurnover.Flow m = money.getOrDefault(s.id(), SellerTurnover.Flow.NONE);
            out.add(new Standing(s, y, m, y.leftMinor(m.receivedMinor(), m.expectedMinor()), notReady(s, rule)));
        }
        return out;
    }

    /** What the split «по обороту» chooses from. */
    List<SellerPick.Candidate> candidates() {
        long reserve = reserveMinor();
        return standings(SellerRule.TURNOVER).stream().filter(s -> s.notReady() == null)
                .map(s -> new SellerPick.Candidate(s.seller().id(), s.seller().share(), s.money().takenMinor(),
                        s.leftMinor() == null ? null : s.leftMinor() - reserve))
                .toList();
    }

    @Nullable
    private String notReady(Seller s, SellerRule rule) {
        return readiness.stream().map(r -> r.notReady(s.id(), rule)).filter(Objects::nonNull).findFirst().orElse(null);
    }

    static String uah(long minor) {
        return MoneyFormat.uah(minor);
    }
}
