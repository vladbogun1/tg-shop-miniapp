package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopVariant;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The goods of a box by their key — a card with its variant — and how they are called and look. */
@Component
class BoxGoods {

    record Face(String title, String variant, String picture) {
    }

    private final ProcurementCatalog catalog;

    BoxGoods(ProcurementCatalog catalog) {
        this.catalog = catalog;
    }

    static String key(SupplyLine l) {
        return Known.key(l.product(), l.variant());
    }

    /** What really came, whatever its line is about. */
    static String key(PreorderBatchItem i) {
        return Known.key(UuidUtil.toUuid(i.getProductId()), i.getVariantId() == null ? null : UuidUtil.toUuid(i.getVariantId()));
    }

    static Choice parse(String goods) {
        try {
            Choice c = Choice.parse(goods);
            if (!c.fresh()) {
                return c;
            }
        } catch (IllegalArgumentException malformed) {
            // the same answer as for goods that are gone
        }
        throw new DomainException.BadRequest(SupplyError.PRODUCT_GONE);
    }

    /** A thing in a box may be anything of the shop, not only what was ordered. */
    void requireSold(String goods) {
        Choice c = parse(goods);
        if (!catalog.sold(c.productId(), c.variantId())) {
            throw new DomainException.BadRequest(SupplyError.PRODUCT_GONE);
        }
    }

    /** Goods of a deleted card and unknown things have no face. */
    Map<String, Face> faces(Collection<String> goods) {
        Map<UUID, ShopCard> cards = catalog.all().stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));
        Map<String, Choice> known = goods.stream().distinct().filter(g -> !BoxCounts.unknown(g))
                .collect(Collectors.toMap(Function.identity(), BoxGoods::parse));
        Map<UUID, String> pictures = catalog.pictures(known.values().stream().map(Choice::productId).distinct().toList());
        return known.entrySet().stream().filter(e -> cards.containsKey(e.getValue().productId())).collect(Collectors.toMap(Map.Entry::getKey, e -> {
            ShopCard c = cards.get(e.getValue().productId());
            String variant = c.variants().stream().filter(v -> v.id().equals(e.getValue().variantId())).map(ShopVariant::name).findFirst().orElse(null);
            return new Face(c.title(), variant, pictures.get(c.id()));
        }));
    }
}
