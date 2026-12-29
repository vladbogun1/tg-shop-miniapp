package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Calculated;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceDecision;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPreview;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptRow;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.AgreedPrice;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The retail prices of a box: what a person is shown, what they decided, and whether every decision still stands when the box is
 * received. No price is ever taken by default.
 */
@Component
class ReceiptPrices {

    private static final long PRICE_MAX = 100_000_000;

    private final SupplyRepository supplies;
    private final BoxGoods goods;
    private final ReceiptTokens tokens;
    private final SupplyAccess access;
    private final AdminDirectory admins;
    private final SupplyJson json;
    private final Clock clock;

    ReceiptPrices(SupplyRepository supplies, BoxGoods goods, ReceiptTokens tokens, SupplyAccess access, AdminDirectory admins, SupplyJson json, Clock clock) {
        this.supplies = supplies;
        this.goods = goods;
        this.tokens = tokens;
        this.access = access;
        this.admins = admins;
        this.json = json;
        this.clock = clock;
    }

    PriceChecks of(SupplyBox b) {
        return b.getPriceChecks() == null ? PriceChecks.EMPTY : json.read(b.getPriceChecks(), PriceChecks.class);
    }

    boolean saw(String token, Calculated c) {
        return tokens.good(token, c.state());
    }

    AgreedPrice decided(Position p, SupplyPriceChoice choice, long admin, Instant now) {
        if (!seen(p).equals(choice.seen())) {
            throw refused(SupplyError.PRICE_BASIS_CHANGED, p.row().goods());
        }
        if (choice.way() == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        Long price = switch (choice.way()) {
            case KEEP -> Long.valueOf(p.tag().priceMinor());
            case MANUAL -> choice.priceMinor();
            case SUGGESTED -> {
                access.requireFinance();
                yield p.suggested();
            }
        };
        if (price == null || price <= 0 || price > PRICE_MAX) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return new AgreedPrice(p.tag(), p.row().accepted(), p.suggested(), price, choice.way(), seen(p), admin, now);
    }

    /** The decision for everything that goes on the shelf; one that is missing or no longer stands refuses the whole box. */
    Map<String, AgreedPrice> agreed(SupplyBox b, Calculated c) {
        Map<String, AgreedPrice> all = of(b).goods();
        Map<String, AgreedPrice> out = new HashMap<>();
        Map<UUID, Long> ofCard = new HashMap<>();
        for (Position p : c.positions()) {
            if (p.row().accepted() == 0) {
                continue;
            }
            AgreedPrice k = all.get(p.row().goods());
            if (k == null) {
                throw refused(SupplyError.PRICE_CONFIRMATION_REQUIRED, p.row().goods());
            }
            if (!k.before().equals(p.tag())) {
                throw refused(SupplyError.PRICE_CHANGED, p.row().goods());
            }
            if (!stands(k, p)) {
                throw refused(SupplyError.PRICE_BASIS_CHANGED, p.row().goods());
            }
            Long other = ofCard.putIfAbsent(BoxGoods.parse(p.row().goods()).productId(), k.chosenMinor());
            if (other != null && other != k.chosenMinor()) {
                throw refused(SupplyError.PRODUCT_PRICE_CONFLICT, p.row().goods());
            }
            out.put(p.row().goods(), k);
        }
        return out;
    }

    private static DomainException.Conflict refused(SupplyError why, String goods) {
        return new DomainException.Conflict(why).withDetails(Map.of("goods", goods));
    }

    private boolean stands(AgreedPrice k, Position p) {
        return k.basis().equals(seen(p));
    }

    private String seen(Position p) {
        return tokens.sign("price|" + p.row().goods() + "|" + p.basis());
    }

    SupplyReceiptPreview preview(long supplyId, SupplyBox b, Calculated c) {
        List<String> recount = c.plan().rows().stream().filter(r -> r.state() == State.RECOUNT).map(Row::goods).toList();
        if (!recount.isEmpty()) {
            return new SupplyReceiptPreview(null, null, recount, 0, 0, 0, 0, List.of());
        }
        Map<String, Position> positions = c.byGoods();
        Map<String, AgreedPrice> checks = of(b).goods();
        Map<String, BoxCounts.Counted> counts = json.read(b.getCounts(), BoxCounts.class).goods();
        Map<String, Face> faces = goods.faces(c.plan().rows().stream().map(Row::goods).toList());
        Set<UUID> made = made(supplyId);
        boolean finance = access.finance();
        List<SupplyReceiptRow> rows = new ArrayList<>();
        for (Row r : c.plan().rows()) {
            Position p = positions.get(r.goods());
            Face f = faces.getOrDefault(r.goods(), new Face(counts.containsKey(r.goods()) ? counts.get(r.goods()).title() : null, null, null));
            int aside = r.state() == State.DISPUTED ? r.counted() : r.extra() + r.extraDamaged();
            rows.add(p == null ? new SupplyReceiptRow(r.goods(), f.title(), null, null, false, r.state(), r.counted(), 0, 0, aside, 0, 0, 0, 0, 0, 0, 0, null)
                    : new SupplyReceiptRow(r.goods(), f.title(), f.variant(), f.picture(), ReceiptCalculation.onSale(p.product()), r.state(), r.counted(),
                    r.accepted(), r.damaged(), aside, r.waiting(), p.stock(), p.stock() + r.accepted(), p.handOut().heldPeople(), p.handOut().heldQty(),
                    p.handOut().notifiedPeople(), p.handOut().freeAfter(), r.accepted() == 0 ? null : price(p, checks.get(r.goods()), made, finance)));
        }
        Instant expires = clock.instant().plus(ReceiptTokens.LIFE);
        return new SupplyReceiptPreview(tokens.token(c.state(), expires), expires, List.of(), rows.stream().mapToInt(SupplyReceiptRow::accepted).sum(),
                rows.stream().mapToInt(SupplyReceiptRow::putAside).sum(), rows.stream().mapToInt(SupplyReceiptRow::waiting).sum(),
                (int) rows.stream().filter(r -> r.price() != null && r.price().decision() == null).count(), rows);
    }

    /** What is asked about goods that get on the shelf without the sheet of a box. */
    SupplyReceiptPrice asked(long supplyId, Position p) {
        return price(p, null, made(supplyId), access.finance());
    }

    private Set<UUID> made(long supplyId) {
        return supplies.findById(supplyId).map(s -> json.read(s.getDetails(), SupplyDetails.class).cards().made().values().stream()
                .map(m -> m.productId()).collect(Collectors.toSet())).orElse(Set.of());
    }

    private SupplyReceiptPrice price(Position p, AgreedPrice k, Set<UUID> made, boolean finance) {
        SupplyPriceDecision decision = k == null || !stands(k, p) ? null
                : new SupplyPriceDecision(k.chosenMinor(), finance ? k.way() : null, admins.displayName(k.by()).orElse(null), k.at());
        return new SupplyReceiptPrice(seen(p), p.tag().priceMinor(), p.tag().compareAtMinor(), finance ? p.suggested() : null, finance ? p.unit() : null,
                made.contains(BoxGoods.parse(p.row().goods()).productId()), p.queue().heldPeople(), decision);
    }
}
