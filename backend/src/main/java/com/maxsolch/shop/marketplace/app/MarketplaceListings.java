package com.maxsolch.shop.marketplace.app;

import com.maxsolch.shop.catalog.app.AdminProductDto;
import com.maxsolch.shop.catalog.app.AdminProductsByIds;
import com.maxsolch.shop.catalog.app.ProductVariantDto;
import com.maxsolch.shop.marketplace.domain.Markup;
import com.maxsolch.shop.marketplace.domain.MarketplaceAccount;
import com.maxsolch.shop.marketplace.domain.MarketplaceListing;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import com.maxsolch.shop.marketplace.infra.MarketplaceListingRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Which Rozetka items are which SKUs of ours. The owner links them by hand: the store page shows the Rozetka items
 * with their link, the linked list shows both sides side by side (stock and price here and there). Linking changes
 * nothing at Rozetka at this stage. Writes are {@link MarketplaceListingWrites}.
 */
@Service
public class MarketplaceListings {

    /** A linked SKU with both sides. {@code suggestedPriceMinor}: see {@link Markup}. */
    public record ListingRow(long id, long externalItemId, @Nullable String externalTitle, String productId, @Nullable String variantId,
                         @Nullable String productTitle, @Nullable String variantName, @Nullable Integer ourStock, @Nullable Long ourPriceMinor,
                         int extraMarkupBp, long suggestedPriceMinor, @Nullable Integer externalStock, @Nullable Long externalPriceMinor,
                         @Nullable Instant externalSeenAt, boolean active) {
    }

    /** A Rozetka item of the store and its link (null = not linked). */
    public record RozetkaItemRow(long id, String name, @Nullable String article, long priceMinor, int stock, @Nullable String url,
                             @Nullable String photo, @Nullable Long listingId) {
    }

    public record RozetkaItemPage(List<RozetkaItemRow> rows, int page, int pageCount) {
    }

    private final MarketplaceAccountWrites accounts;
    private final MarketplaceListingRepository listings;
    private final MarketplaceListingWrites writes;
    private final RozetkaSessions sessions;
    private final RozetkaGateway rozetka;
    private final AdminProductsByIds products;

    public MarketplaceListings(MarketplaceAccountWrites accounts, MarketplaceListingRepository listings,
                               MarketplaceListingWrites writes, RozetkaSessions sessions, RozetkaGateway rozetka,
                               AdminProductsByIds products) {
        this.accounts = accounts;
        this.listings = listings;
        this.writes = writes;
        this.sessions = sessions;
        this.rozetka = rozetka;
        this.products = products;
    }

    /** One page of the store's items as Rozetka shows them now; what it shows of linked ones is remembered. */
    public RozetkaItemPage remote(int page) {
        MarketplaceAccount account = accounts.require(MarketplaceAccounts.CHANNEL);
        RozetkaGateway.Chunk<RozetkaGateway.Item> items = sessions.call(account, token -> rozetka.items(token, page));
        Map<Long, Long> linked = writes.seen(account.getId(), items.rows());
        List<RozetkaItemRow> rows = items.rows().stream()
                .map(i -> new RozetkaItemRow(i.id(), i.name(), i.article(), i.priceMinor(), i.stock(), i.url(), i.photo(),
                        linked.get(i.id())))
                .toList();
        return new RozetkaItemPage(rows, Math.max(1, page), items.pageCount());
    }

    /** All links of the store with our product, stock and price next to Rozetka's last known ones. */
    public List<ListingRow> linked() {
        MarketplaceAccount account = accounts.find(MarketplaceAccounts.CHANNEL).orElse(null);
        if (account == null) {
            return List.of();
        }
        List<MarketplaceListing> rows = listings.findByAccountIdOrderByIdAsc(account.getId());
        Map<String, AdminProductDto> byId = products.byIds(rows.stream()
                        .map(l -> UuidUtil.toString(l.getProductId())).distinct().toList()).stream()
                .collect(Collectors.toMap(AdminProductDto::id, Function.identity(), (a, b) -> a));
        List<ListingRow> out = new ArrayList<>(rows.size());
        for (MarketplaceListing l : rows) {
            out.add(linked(l, byId.get(UuidUtil.toString(l.getProductId())), account.getCommissionBp()));
        }
        return out;
    }

    private static ListingRow linked(MarketplaceListing l, AdminProductDto p, int commissionBp) {
        String variantId = l.getVariantId() == null ? null : UuidUtil.toString(l.getVariantId());
        ProductVariantDto variant = null;
        if (p != null && variantId != null && p.variants() != null) {
            Map<String, ProductVariantDto> variants = new HashMap<>();
            p.variants().forEach(v -> variants.put(v.id(), v));
            variant = variants.get(variantId);
        }
        Integer stock = p == null ? null : variant != null ? Integer.valueOf(variant.stock())
                : variantId == null ? Integer.valueOf(p.stock()) : null;
        Long price = p == null ? null : p.priceMinor();
        return new ListingRow(l.getId(), l.getExternalItemId(), l.getExternalTitle(), UuidUtil.toString(l.getProductId()),
                variantId, p == null ? null : p.title(), variant == null ? null : variant.name(), stock, price,
                l.getExtraMarkupBp(), price == null ? 0 : Markup.price(price, commissionBp, l.getExtraMarkupBp()),
                l.getExternalStock(), l.getExternalPriceMinor(),
                l.getExternalSeenAt(), l.active());
    }
}
