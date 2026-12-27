package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.infra.ProcurementCatalogQueries;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What a supply may ask the catalogue: the cards its lines are matched with. */
@Service
public class ProcurementCatalog {

    /** @param variants empty — the product itself is sold */
    public record ShopCard(UUID id, String title, boolean active, boolean archived, long priceMinor, Long compareAtMinor, int stock,
                           List<ShopVariant> variants) {
    }

    public record ShopVariant(UUID id, String name, int stock) {
    }

    private final ProcurementCatalogQueries queries;

    public ProcurementCatalog(ProcurementCatalogQueries queries) {
        this.queries = queries;
    }

    /** Every card, archived ones too: the words of an order may mean something the shop no longer shows. */
    @Transactional(readOnly = true)
    public List<ShopCard> all() {
        Map<UUID, List<ShopVariant>> variants = new HashMap<>();
        queries.variants().forEach(v -> variants.computeIfAbsent(UuidUtil.toUuid((byte[]) v[0]), k -> new ArrayList<>())
                .add(new ShopVariant(UuidUtil.toUuid((byte[]) v[1]), (String) v[2], ((Number) v[3]).intValue())));
        return queries.products().stream().map(p -> {
            UUID id = UuidUtil.toUuid((byte[]) p[0]);
            return new ShopCard(id, (String) p[1], (Boolean) p[2], (Boolean) p[3], ((Number) p[4]).longValue(),
                    p[5] == null ? null : ((Number) p[5]).longValue(), ((Number) p[6]).intValue(), variants.getOrDefault(id, List.of()));
        }).toList();
    }

    /** There is such an execution: a product with variants is sold only by the variant. */
    @Transactional(readOnly = true)
    public boolean sold(UUID productId, UUID variantId) {
        return all().stream().filter(c -> c.id().equals(productId)).anyMatch(c -> c.variants().isEmpty() ? variantId == null
                : c.variants().stream().anyMatch(v -> v.id().equals(variantId)));
    }

    /** A variant may be added to it: a card with units and without variants has nobody to say which variant they are. */
    @Transactional(readOnly = true)
    public void requireNewVariant(UUID productId) {
        ShopCard c = all().stream().filter(x -> x.id().equals(productId)).findFirst()
                .orElseThrow(() -> new DomainException.NotFound(CatalogError.PRODUCT_NOT_FOUND));
        if (c.variants().isEmpty() && c.stock() != 0) {
            throw new DomainException.Conflict(CatalogError.FIRST_VARIANT_HAS_STOCK, c.title());
        }
    }

    /** The first picture of each; a card without one is not here. */
    @Transactional(readOnly = true)
    public Map<UUID, String> pictures(Collection<UUID> ids) {
        Map<UUID, String> out = new HashMap<>();
        if (!ids.isEmpty()) {
            queries.pictures(ids.stream().map(UuidUtil::toBytes).toList())
                    .forEach(i -> out.putIfAbsent(UuidUtil.toUuid((byte[]) i[0]), (String) i[1]));
        }
        return out;
    }
}
