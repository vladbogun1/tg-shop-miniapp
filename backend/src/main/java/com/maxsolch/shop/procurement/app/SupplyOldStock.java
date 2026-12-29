package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.domain.BatchLimits;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import com.maxsolch.shop.procurement.domain.SaleImpact.SupplyOrderSold;
import com.maxsolch.shop.procurement.domain.SaleImpact.SupplySoldNow;
import com.maxsolch.shop.procurement.domain.SupplyError;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Goods that came by no supply: what was on the shelf before the supplies and what was added by hand. A person writes what they were
 * bought for. Units of one product with different purchase prices stay apart, so a price that is known is not written over by the way.
 */
@Service
public class SupplyOldStock {

    private static final int AT_ONCE = 500;

    /**
     * Units of one product (variant) with one purchase price.
     *
     * @param units     on the shelf
     * @param gone      sold or taken by orders
     * @param unitMinor UAH kopecks with the delivery; null — not known
     */
    public record SupplyOldGoods(List<Long> lots, String productId, @Nullable String variantId, String title, @Nullable String variant, @Nullable String picture,
                                 int units, int gone, @Nullable Long unitMinor, long priceMinor, boolean archived) {
    }

    /** @param lots, wasMinor what the person saw. @param unitMinor null — it is not known after all */
    public record SupplyOldPrice(List<Long> lots, UUID productId, @Nullable UUID variantId, @Nullable Long wasMinor, @Nullable Long unitMinor) {
    }

    /**
     * @param reasonNeeded a price that was known changes, or something is said to have cost nothing
     * @param profitBeforeMinor of the sold units of these goods; null — the cost of some of them is not known
     */
    public record SupplyOldPricesPreview(@Nullable String token, Instant expiresAt, int units, int sold, int reserved, @Nullable Long profitBeforeMinor,
                                         @Nullable Long profitAfterMinor, boolean reasonNeeded) {
    }

    public record SupplyOldPricesDone(int changed, @Nullable String reason, List<SupplyOldPrice> prices) {
    }

    private final LotLedger ledger;
    private final Products products;
    private final LineProducts goods;
    private final SaleImpact sales;
    private final SupplyCommands commands;
    private final ReceiptTokens tokens;
    private final SupplyJson json;
    private final Clock clock;

    SupplyOldStock(LotLedger ledger, Products products, LineProducts goods, SaleImpact sales, SupplyCommands commands, ReceiptTokens tokens, SupplyJson json,
                   Clock clock) {
        this.ledger = ledger;
        this.products = products;
        this.goods = goods;
        this.sales = sales;
        this.commands = commands;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    /** What is still on the shelf; units of the same goods and price that are gone get the price together with them. */
    @Transactional(readOnly = true)
    public List<SupplyOldGoods> all() {
        Map<List<Object>, List<StockLot>> found = ledger.allLots().stream().filter(l -> !l.batch() && l.getQtyIn() > 0)
                .collect(Collectors.groupingBy(l -> Arrays.asList(Lines.key(l.getProductId(), l.getVariantId()), l.getUnitCostMinor()), LinkedHashMap::new,
                        Collectors.toList()));
        found.values().removeIf(lots -> left(lots) <= 0);
        Map<String, Product> byId = goods.productsOf(found.values().stream().map(l -> l.getFirst().getProductId()).toList());
        return found.values().stream().map(lots -> row(byId.get(UuidUtil.toString(lots.getFirst().getProductId())), lots)).filter(Objects::nonNull)
                .sorted(Comparator.comparing(SupplyOldGoods::title, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(r -> r.variant() == null ? "" : r.variant()).thenComparing(r -> r.lots().getFirst())).toList();
    }

    private static SupplyOldGoods row(Product p, List<StockLot> lots) {
        if (p == null) {
            return null;
        }
        StockLot l = lots.getFirst();
        ProductVariant v = p.variant(l.getVariantId());
        int left = left(lots);
        return new SupplyOldGoods(lots.stream().map(StockLot::getId).sorted().toList(), UuidUtil.toString(p.getId()),
                l.getVariantId() == null ? null : UuidUtil.toString(l.getVariantId()), p.getTitle(), v == null ? null : v.getName(), p.firstImageUrl(), left,
                lots.stream().mapToInt(StockLot::getQtyIn).sum() - left, l.getUnitCostMinor(), p.getPriceMinor(), p.isArchived());
    }

    public SupplyOldPricesPreview preview(List<SupplyOldPrice> prices) {
        requirePrices(prices);
        return commands.rehearse(Set.of(), none -> {
            Instant expires = clock.instant().plus(ReceiptTokens.LIFE);
            return write(prices, tokens.token(state(prices), expires), expires);
        });
    }

    public SupplyOldPricesDone apply(UUID key, List<SupplyOldPrice> prices, String reason, String token) {
        requirePrices(prices);
        String why = reasonNeeded(prices) || reason != null && !reason.isBlank() ? SupplyReason.required(reason) : null;
        return commands.alone(new Command(key, null, "OLD_STOCK_PRICES", Arrays.asList(prices, why, token)), SupplyOldPricesDone.class, () -> {
            SupplyOldPricesPreview now = write(prices, null, clock.instant());
            if (!tokens.good(token, state(prices))) {
                throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", now));
            }
            return new SupplyOldPricesDone(prices.size(), why, prices);
        });
    }

    /** All of them or none: every price is compared with what its author saw before the first one is written. */
    private SupplyOldPricesPreview write(List<SupplyOldPrice> prices, String token, Instant expires) {
        // in the order of the text of the id, like everywhere; the lots are read only after it
        prices.stream().map(SupplyOldPrice::productId).distinct().sorted(Comparator.comparing(UUID::toString))
                .forEach(p -> products.findByIdForUpdate(UuidUtil.toBytes(p)).orElseThrow(() -> new DomainException.Conflict(SupplyError.LOT_CHANGED)));
        Map<SupplyOldPrice, List<StockLot>> own = new LinkedHashMap<>();
        prices.forEach(p -> own.put(p, seen(p)));
        List<StockLot> lots = own.values().stream().flatMap(List::stream).toList();
        List<Long> ids = lots.stream().map(StockLot::getId).toList();
        SupplySoldNow before = sales.ofLots(ids);
        own.forEach((p, its) -> its.forEach(l -> {
            l.setUnitCostMinor(p.unitMinor());
            l.setUnitExtraMinor(null);
            l.setCostGuessed(false);
        }));
        ledger.saveLots(lots);
        SupplySoldNow after = sales.ofLots(ids);
        return new SupplyOldPricesPreview(token, expires, left(lots), after.orders().stream().mapToInt(SupplyOrderSold::units).sum(), after.reserved(),
                before.profitMinor(), after.profitMinor(), reasonNeeded(prices));
    }

    private List<StockLot> seen(SupplyOldPrice p) {
        List<StockLot> now = ledger.lotsOfLine(UuidUtil.toBytes(p.productId()), p.variantId() == null ? null : UuidUtil.toBytes(p.variantId())).stream()
                .filter(l -> !l.batch() && l.getQtyIn() > 0 && Objects.equals(l.getUnitCostMinor(), p.wasMinor())).toList();
        if (now.isEmpty() || !now.stream().map(StockLot::getId).collect(Collectors.toSet()).equals(new HashSet<>(p.lots()))) {
            throw new DomainException.Conflict(SupplyError.LOT_CHANGED);
        }
        return now;
    }

    private static void requirePrices(List<SupplyOldPrice> prices) {
        if (prices == null || prices.isEmpty() || prices.size() > AT_ONCE || prices.stream().anyMatch(p -> p == null || p.productId() == null || p.lots() == null
                || Objects.equals(p.wasMinor(), p.unitMinor()))
                || prices.stream().map(p -> Arrays.asList(p.productId(), p.variantId(), p.wasMinor())).distinct().count() < prices.size()) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        prices.forEach(p -> BatchLimits.unitPrice(p.unitMinor()));
    }

    private static boolean reasonNeeded(List<SupplyOldPrice> prices) {
        return prices.stream().anyMatch(p -> p.wasMinor() != null || Objects.equals(p.unitMinor(), 0L));
    }

    /** What the person agreed to. A sale made meanwhile changes nothing here. */
    private String state(List<SupplyOldPrice> prices) {
        return "old-stock|" + json.write(prices);
    }

    private static int left(List<StockLot> lots) {
        return lots.stream().mapToInt(StockLot::getQtyLeft).sum();
    }
}
