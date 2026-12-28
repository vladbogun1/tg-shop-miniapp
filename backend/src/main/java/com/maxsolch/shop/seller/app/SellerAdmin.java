package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.seller.domain.SellerError;
import com.maxsolch.shop.seller.domain.SellerRule;
import com.maxsolch.shop.seller.domain.SellerYear;
import com.maxsolch.shop.seller.infra.SellerStore;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.stream.Collectors;

/** «ФОПы» in the settings: who has turned over how much, the limits and the rule new orders are split by. */
@Service
public class SellerAdmin {

    private static final int MAX_SHARE = 100;
    /** 100 млрд ₴: anything above is a typo. */
    private static final long MAX_MINOR = 10_000_000_000_000L;

    private final Sellers sellers;
    private final SellerStore store;
    private final SellerPlan plan;
    private final SettingsService settings;
    private final AdminAuditService audit;
    private final TransactionTemplate tx;

    SellerAdmin(Sellers sellers, SellerStore store, SellerPlan plan, SettingsService settings, AdminAuditService audit,
                TransactionTemplate tx) {
        this.sellers = sellers;
        this.store = store;
        this.plan = plan;
        this.settings = settings;
        this.audit = audit;
        this.tx = tx;
    }

    /**
     * @param receivedMinor this year's money through the shop, refunds taken off
     * @param expectedMinor the unpaid rest of its open orders
     * @param leftMinor     what is left of the limit with those counted in; null = no limit entered
     * @param toShip        its orders without a waybill yet
     * @param notReady      why it cannot take new orders; null = it can
     */
    public record SellerView(String id, String name, boolean main, int share, long receivedMinor, long expectedMinor,
                             @Nullable Long limitMinor, long otherIncomeMinor, @Nullable Long leftMinor, int toShip,
                             @Nullable String notReady) {
    }

    /** @param turnoverBlocked why «по обороту» cannot be switched on now; null = it can */
    public record SellersResponse(SellerRule rule, long reserveMinor, int year, List<SellerView> sellers,
                                  @Nullable String turnoverBlocked) {
    }

    public record SellerOption(String id, String name, boolean main) {
    }

    public record PlanRequest(int share, @Nullable Long limitMinor, long otherIncomeMinor) {
    }

    public SellersResponse overview() {
        SellerRule rule = plan.rule();
        List<SellerView> views = plan.standings(rule).stream().map(s -> new SellerView(s.seller().id(), s.seller().name(),
                s.seller().main(), s.seller().share(), s.money().receivedMinor(), s.money().expectedMinor(),
                s.year().limitMinor(), s.year().otherIncomeMinor(), s.leftMinor(), s.money().toShip(), s.notReady())).toList();
        DomainException blocked = turnoverBlocked();
        return new SellersResponse(rule, plan.reserveMinor(), plan.year(), views, blocked == null ? null : blocked.getMessage());
    }

    /** For the order screen: names only. */
    public List<SellerOption> options() {
        return sellers.all().stream().map(s -> new SellerOption(s.id(), s.name(), s.main())).toList();
    }

    /** Before it becomes the main one: a seller whose own cashier has lost its token would stop online payments. */
    @Nullable
    public String notReadyAsMain(byte[] id) {
        return plan.notReady(sellers.of(id), SellerRule.FIXED);
    }

    public SellersResponse setRule(SellerRule rule, long reserveMinor) {
        requireAmount(reserveMinor);
        if (rule == SellerRule.TURNOVER) {
            DomainException blocked = turnoverBlocked();
            if (blocked != null) {
                throw blocked;
            }
        }
        settings.putSystem(SellerPlan.RESERVE, String.valueOf(reserveMinor));
        settings.putSystem(SellerPlan.RULE, rule.name());
        if (plan.rule() != rule || plan.reserveMinor() != reserveMinor) {
            throw new IllegalStateException("The seller rule was not saved"); // putSystem only logs a failure
        }
        audit.record("SELLER_RULE", "SETTINGS", "sellers", rule == SellerRule.TURNOVER
                ? "новые заказы делятся между ФОПами по обороту, запас до лимита " + SellerPlan.uah(reserveMinor)
                : "новые заказы идут основному ФОПу");
        return overview();
    }

    /** The share and this year's limit and outside income of one seller. */
    public SellersResponse setPlan(String id, PlanRequest body) {
        Seller s = sellers.require(id);
        if (body.share() < 0 || body.share() > MAX_SHARE) {
            throw new DomainException.BadRequest(SellerError.SHARE_INVALID, MAX_SHARE);
        }
        requireAmount(body.otherIncomeMinor());
        Long limit = body.limitMinor() == null || body.limitMinor() == 0 ? null : body.limitMinor(); // 0 = not set
        requireAmount(limit == null ? 0 : limit);
        tx.executeWithoutResult(t -> {
            store.setShare(UuidUtil.toBytes(s.id()), body.share());
            store.setYear(UuidUtil.toBytes(s.id()), plan.year(), new SellerYear(limit, body.otherIncomeMinor()));
        });
        audit.record("SELLER_PLAN", "SETTINGS", s.id(), "ФОП «" + s.name() + "», " + plan.year() + ": доля " + body.share()
                + ", лимит " + (limit == null ? "не задан" : SellerPlan.uah(limit))
                + ", доход вне магазина " + SellerPlan.uah(body.otherIncomeMinor()));
        return overview();
    }

    /** Under the split every seller with a share must be able to take the order whole: its own cashier included. */
    @Nullable
    private DomainException turnoverBlocked() {
        List<SellerPlan.Standing> shared = plan.standings(SellerRule.TURNOVER).stream()
                .filter(s -> s.seller().share() > 0).toList();
        if (shared.size() < 2) {
            return new DomainException.BadRequest(SellerError.TURNOVER_NEEDS_TWO,
                    shared.stream().map(s -> s.seller().name()).collect(Collectors.joining(", ")));
        }
        return shared.stream().filter(s -> s.notReady() != null).findFirst()
                .map(s -> (DomainException) new DomainException.BadRequest(SellerError.TURNOVER_NOT_READY,
                        s.seller().name(), s.notReady()))
                .orElse(null);
    }

    private static void requireAmount(long minor) {
        if (minor < 0 || minor > MAX_MINOR) {
            throw new DomainException.BadRequest(SellerError.AMOUNT_INVALID);
        }
    }
}
