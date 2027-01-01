package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.app.ParcelSizeService.CartLine;
import com.maxsolch.shop.delivery.app.ParcelSizeService.PackedGoods;
import com.maxsolch.shop.delivery.domain.NpBox;
import com.maxsolch.shop.delivery.domain.PackingMemoryEntry;
import com.maxsolch.shop.delivery.domain.Parcel;
import com.maxsolch.shop.delivery.domain.ShipmentStaleness;
import com.maxsolch.shop.delivery.domain.ShipmentStaleness.GoodsLine;
import com.maxsolch.shop.delivery.infra.PackingMemoryStore;
import com.maxsolch.shop.order.app.ShippingOrder;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.settings.app.SettingsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What the packers usually put a cart into, for «≈ доставка» at the checkout. Sizes alone pick a bag for a keyboard
 * that always leaves in a box; the packers' own choices do not. A cart is looked up by:
 * <ol>
 *   <li>exactly these goods ({@code cart:} — gifts left out, a cart has none);</li>
 *   <li>the same set of categories ({@code kind:}, e.g. one magnetic keyboard), once it repeated
 *       {@value #KIND_MIN_USES} times;</li>
 *   <li>else the sizes ({@link ParcelSizeService#forCart}).</li>
 * </ol>
 * The keys live in {@code np_packing_memory} beside the orders' own ({@link ShipmentFacts#goodsKey}), which stay as they
 * are: a waybill stores that hash to know it is stale. V136 filled the cart keys from earlier packings with the same
 * formula in SQL. One box per parcel: several seats teach nothing.
 */
@Slf4j
@Component
class PackingHabits {

    /** One packing of a category set may be a one-off; replayed on 497 orders, two gave the closest prices. */
    static final int KIND_MIN_USES = 2;

    private final ParcelSizeService parcels;
    private final NpBoxCatalog boxes;
    private final PackingMemoryStore memory;
    private final SettingsService settings;

    PackingHabits(ParcelSizeService parcels, NpBoxCatalog boxes, PackingMemoryStore memory, SettingsService settings) {
        this.parcels = parcels;
        this.boxes = boxes;
        this.memory = memory;
        this.settings = settings;
    }

    /**
     * The parcel a cart will most likely travel in. «Документи» stay documents, as in {@link BoxSuggestion}. For a
     * parcel locker only a box its cell takes: NP refuses to price a bigger one and the hint would disappear.
     */
    Parcel forCart(List<CartLine> lines, NpServiceType service) {
        Parcel bySize = parcels.forCart(lines);
        if (bySize.documents()) {
            return bySize;
        }
        PackedGoods goods = parcels.packedGoods(lines);
        if (goods.units().isEmpty()) {
            return bySize;
        }
        String exact = exactKey(lines);
        String kind = kindKey(goods.categories());
        List<PackingMemoryEntry> known = memory.boxesFor(List.of(exact, kind));
        boolean locker = service == NpServiceType.POSTOMAT;
        return usual(known, exact, 1, goods, locker).or(() -> usual(known, kind, KIND_MIN_USES, goods, locker))
                .orElse(bySize);
    }

    /** {@code known} is ordered by uses: the first box the packers still have wins. */
    private Optional<Parcel> usual(List<PackingMemoryEntry> known, String key, int minUses, PackedGoods goods,
                                   boolean locker) {
        for (PackingMemoryEntry e : known) {
            if (!e.goodsSig().equals(key) || e.uses() < minUses) {
                continue;
            }
            Optional<NpBox> box = boxes.findUsable(e.boxId());
            if (box.isPresent() && BoxSuggestion.fits(box.get(), e.heightMm())) {
                Parcel parcel = BoxSuggestion.of(box.get(), e, goods.units()).parcel();
                if (!locker || PostomatLimits.takes(null, parcel, settings)) {
                    return Optional.of(parcel);
                }
            }
        }
        return Optional.empty();
    }

    /** The packer confirmed this box: remembered for the order's goods and for carts like it. */
    void learn(ShippingOrder order, PackingMemoryEntry packed, Instant at) {
        memory.remember(packed, at);
        try {
            learnForCarts(order, packed, at);
        } catch (RuntimeException e) {
            // The waybill is made and the box is saved: a price hint is no reason to fail the packing.
            log.warn("Packing of order {} not remembered for carts: {}", order.shortId(), e.toString());
        }
    }

    private void learnForCarts(ShippingOrder order, PackingMemoryEntry packed, Instant at) {
        List<CartLine> bought = ParcelSizeService.lines(order, false);
        Optional<NpBox> box = boxes.find(packed.boxId());
        if (bought.isEmpty() || box.isEmpty()) {
            return;
        }
        boolean bag = box.get().bag();
        // A bag is as thick as its goods: one key for all of them, or its uses would be split by thickness.
        String boxKey = bag ? UuidUtil.toString(packed.boxId()) + "@bag" : packed.boxKey();
        for (String key : List.of(exactKey(bought), kindKey(parcels.packedGoods(bought).categories()))) {
            memory.remember(new PackingMemoryEntry(key, boxKey, packed.boxId(), packed.lengthMm(), packed.widthMm(),
                    bag ? null : packed.heightMm(), 1, at), at);
        }
    }

    static String exactKey(List<CartLine> lines) {
        Map<String, GoodsLine> merged = new TreeMap<>();
        for (CartLine l : lines) {
            if (l == null || l.productId() == null || l.quantity() <= 0) {
                continue;
            }
            String variant = l.variantId() == null || l.variantId().isBlank() ? null : l.variantId();
            merged.merge(l.productId() + ':' + variant, new GoodsLine(l.productId(), variant, l.quantity()),
                    (a, b) -> new GoodsLine(a.productId(), a.variantId(), a.quantity() + b.quantity()));
        }
        return "cart:" + ShipmentStaleness.goodsKey(List.copyOf(merged.values()));
    }

    static String kindKey(Map<String, Integer> categories) {
        return "kind:" + ShipmentStaleness.hash(String.join(",",
                categories.entrySet().stream().map(e -> e.getKey() + ':' + e.getValue()).sorted().toList()));
    }
}
