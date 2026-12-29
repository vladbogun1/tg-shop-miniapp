package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopVariant;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.domain.DraftGoods;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyChange.Typed;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A draft that begins with goods the shop already knows: chosen in «Что заказать», or the same as in another supply. What they
 * cost this time nobody has said yet, so the price is asked like that of any line without one.
 */
@Service
public class SupplyStarting {

    private static final int LINES_MAX = 200;

    /** @param variantId null — the product has no variants */
    public record SupplyWish(UUID productId, UUID variantId, int qty) {
    }

    /** @param product as the edit of a line writes it; null — it is not sold any more, so the person is asked */
    private record Start(String title, String variant, Integer qty, String product) {
    }

    private final SupplyCommands commands;
    private final Supplies started;
    private final SupplyEdits edits;
    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final ProcurementCatalog catalog;
    private final SupplyJson json;

    public SupplyStarting(SupplyCommands commands, Supplies started, SupplyEdits edits, SupplyRepository supplies, SupplyDocumentRepository documents,
                          SupplyLineRepository lines, ProcurementCatalog catalog, SupplyJson json) {
        this.commands = commands;
        this.started = started;
        this.edits = edits;
        this.supplies = supplies;
        this.documents = documents;
        this.lines = lines;
        this.catalog = catalog;
        this.json = json;
    }

    public SupplyMutation withGoods(UUID key, List<SupplyWish> goods) {
        if (goods == null || goods.isEmpty() || goods.size() > LINES_MAX || goods.stream().anyMatch(g -> g == null || g.productId() == null)) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return commands.create(new Command(key, null, "CREATE", goods), () -> {
            Map<String, Start> sold = sold();
            return begin(key, null, goods.stream().map(g -> {
                Start s = sold.get(Known.key(g.productId(), g.variantId()));
                if (s == null) {
                    throw new DomainException.Conflict(SupplyError.PRODUCT_GONE);
                }
                if (SupplyEdit.QTY.clean(String.valueOf(g.qty())) == null) {
                    throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
                }
                return new Start(s.title, s.variant, g.qty(), s.product);
            }).toList());
        });
    }

    /** The supplier, the goods and how many were ordered; not the pictures, the money, the delivery or what has come. */
    public SupplyMutation copy(long id, UUID key) {
        return commands.create(new Command(key, null, "COPY", id), () -> {
            Supply of = supplies.findById(id).filter(s -> !s.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            Map<String, Start> sold = sold();
            List<Start> same = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(of.getId()).stream()
                    .filter(l -> l.getState() == SupplyLine.State.ACTIVE).map(l -> again(l, sold)).toList();
            if (same.isEmpty()) {
                throw new DomainException.Conflict(SupplyError.NOTHING_LEFT);
            }
            return begin(key, supplier(of), same);
        });
    }

    private Supply begin(UUID key, String supplier, List<Start> goods) {
        Supply s = started.open(null, Supply.Phase.REVIEW);
        List<Said> said = new ArrayList<>();
        List<Typed> typed = new ArrayList<>();
        if (supplier != null) {
            said.add(new Said(DraftGoods.TYPED, Field.SUPPLIER, null, new Fact(supplier, null)));
        }
        for (Start g : goods) {
            String line = "m-" + key + "-" + typed.size();
            typed.add(new Typed(null, new TypedLine(line, null, g.title, g.variant)));
            said.add(new Said(line, Field.NAME, null, new Fact("LOOKED", null)));
            if (g.qty != null) {
                said.add(new Said(line, Field.QTY, null, new Fact(g.qty.toString(), null)));
            }
            if (g.product != null) {
                said.add(new Said(line, Field.PRODUCT, null, new Fact(g.product, null)));
            }
        }
        edits.apply(s, json.read(s.getDetails(), SupplyDetails.class), new SupplyChange(1, said, typed, null, null, null));
        return s;
    }

    /** By the words of that order; of an old supply without them — as the shop calls it. */
    private static Start again(SupplyLine l, Map<String, Start> sold) {
        Start card = l.product() == null ? null : sold.get(Known.key(l.product(), l.variant()));
        String title = l.getTitleOriginal() == null ? card == null ? l.getTitleRu() : card.title : l.getTitleOriginal();
        return new Start(title == null ? "Товар" : title, l.getVariantOriginal(), l.getQtyOrdered(), card == null ? null : card.product);
    }

    /** The one supplier of all its orders; several cannot be put on one new order. */
    private String supplier(Supply of) {
        List<Long> all = documents.findBySupplyIdOrderById(of.getId()).stream().filter(SupplyDocument::live).map(SupplyDocument::getSupplierId)
                .distinct().toList();
        return all.size() == 1 ? Objects.toString(all.getFirst(), null) : null;
    }

    private Map<String, Start> sold() {
        Map<String, Start> out = new HashMap<>();
        for (ShopCard c : catalog.all()) {
            if (c.variants().isEmpty()) {
                out.put(Known.key(c.id(), null), new Start(c.title(), null, null, Known.key(c.id(), null)));
            }
            for (ShopVariant v : c.variants()) {
                out.put(Known.key(c.id(), v.id()), new Start(c.title(), v.name(), null, Known.key(c.id(), v.id())));
            }
        }
        return out;
    }
}
