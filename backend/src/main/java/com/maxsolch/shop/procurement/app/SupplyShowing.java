package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductShelf;
import com.maxsolch.shop.catalog.app.ProductShelf.OnShelf;
import com.maxsolch.shop.catalog.domain.ShelfPlan;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfAction;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfCard;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfPlan;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfPreview;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfRefusal;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Whether customers see the goods of a fixed supply. Only the cards a person has chosen, all of them or none, and only as they were
 * when the person looked. To agree to a price or to receive goods shows nothing.
 */
@Service
public class SupplyShowing {

    private static final String FROM = "из поставки №";

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final SupplyBoxes boxes;
    private final ProductShelf shelf;
    private final ReceiptTokens tokens;
    private final AdminDirectory admins;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final Clock clock;

    public SupplyShowing(SupplyCommands commands, SupplyRepository supplies, SupplyBoxes boxes, ProductShelf shelf, ReceiptTokens tokens,
                         AdminDirectory admins, SiteRevalidator site, CurrentActor actor, Clock clock) {
        this.commands = commands;
        this.supplies = supplies;
        this.boxes = boxes;
        this.shelf = shelf;
        this.tokens = tokens;
        this.admins = admins;
        this.site = site;
        this.actor = actor;
        this.clock = clock;
    }

    /** Every card of the supply. */
    @Transactional(readOnly = true)
    public List<SupplyShelfCard> cards(long id) {
        Map<UUID, Integer> coming = coming(supply(id));
        return cards(coming, coming.keySet(), false);
    }

    @Transactional(readOnly = true)
    public SupplyShelfPreview preview(long id, List<UUID> productIds, SupplyShelfAction action) {
        return preview(chosen(coming(supply(id)), productIds, action, false), action);
    }

    /** @param reason only and always for KEEP_HIDDEN; @param queue only when there are people to tell */
    public SupplyMutation apply(long id, UUID key, Long version, List<UUID> productIds, SupplyShelfAction action, SupplyQueueAction queue, String reason,
                                String token) {
        String why = action == SupplyShelfAction.KEEP_HIDDEN ? SupplyReason.required(reason) : null;
        return commands.run(id, new Command(key, version, "SHELF", Arrays.asList(productIds, action, queue, why, token)), s -> {
            List<SupplyShelfCard> cards = chosen(coming(s), productIds, action, true);
            if (!tokens.good(token, state(cards, action))) {
                throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", preview(cards, action)));
            }
            requireAllowed(cards, action);
            if (!choices(cards, action).isEmpty() && queue != SupplyQueueAction.CLOSE) {
                throw new DomainException.Conflict(SupplyError.QUEUE_CHOICE_REQUIRED).withDetails(Map.of("choices", choices(cards, action)));
            }
            Instant now = clock.instant();
            cards.forEach(c -> act(UUID.fromString(c.productId()), action, why, FROM + id, now));
            if (action == SupplyShelfAction.SHOW || action == SupplyShelfAction.HIDE) {
                site.allChanged();
            }
            return Outcome.of(SupplyChange.note(action + ": " + cards.stream().map(SupplyShelfCard::title).collect(Collectors.joining(", ")))).because(why);
        });
    }

    private void act(UUID product, SupplyShelfAction action, String why, String from, Instant now) {
        long admin = actor.userId();
        switch (action) {
            case SHOW -> shelf.show(product, admin, from);
            case HIDE -> shelf.hide(product, admin, from);
            case LATER -> shelf.plan(product, new ShelfPlan(ShelfPlan.State.LATER, null, admin, now));
            case KEEP_HIDDEN -> shelf.plan(product, new ShelfPlan(ShelfPlan.State.KEEP_HIDDEN, why, admin, now));
            case UNDECIDED -> shelf.plan(product, null);
        }
    }

    private Supply supply(long id) {
        return supplies.findById(id).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    /** The cards appear in the shop when the order is fixed; units still expected by card. */
    private Map<UUID, Integer> coming(Supply s) {
        if (s.getPhase().draft()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        boolean expected = s.getPhase().expected();
        return boxes.own(s.getId()).stream().filter(l -> l.getProductId() != null)
                .collect(Collectors.toMap(SupplyLine::product, l -> expected ? l.waiting() : 0, Integer::sum));
    }

    private List<SupplyShelfCard> chosen(Map<UUID, Integer> coming, List<UUID> productIds, SupplyShelfAction action, boolean lock) {
        if (action == null || productIds == null || productIds.isEmpty() || productIds.stream().anyMatch(p -> p == null || !coming.containsKey(p))) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return cards(coming, Set.copyOf(productIds), lock);
    }

    private List<SupplyShelfCard> cards(Map<UUID, Integer> coming, Set<UUID> products, boolean lock) {
        return shelf.look(products, lock).stream().map(c -> card(c, coming.get(c.id()))).toList();
    }

    private SupplyShelfCard card(OnShelf c, int coming) {
        ShelfPlan p = c.plan();
        Map<SupplyShelfAction, SupplyShelfRefusal> refused = new EnumMap<>(SupplyShelfAction.class);
        for (SupplyShelfAction a : SupplyShelfAction.values()) {
            SupplyShelfRefusal no = refusal(a, c, coming);
            if (no != null) {
                refused.put(a, no);
            }
        }
        return new SupplyShelfCard(c.id().toString(), c.title(), c.picture(), c.active(), c.archived(), c.priceMinor(), c.stock(), c.free(), c.people(),
                c.held(), coming, c.missing(), p == null ? null : new SupplyShelfPlan(p.getState(), p.getReason(),
                p.getAdminId() == null ? null : admins.displayName(p.getAdminId()).orElse(null), p.getAt()), refused);
    }

    private static SupplyShelfRefusal refusal(SupplyShelfAction action, OnShelf c, int coming) {
        ShelfPlan.State plan = c.plan() == null ? null : c.plan().getState();
        return switch (action) {
            case SHOW -> c.archived() ? SupplyShelfRefusal.ARCHIVED : c.active() ? SupplyShelfRefusal.ALREADY
                    : c.missing().isEmpty() ? null : SupplyShelfRefusal.INCOMPLETE;
            case HIDE -> c.active() ? null : SupplyShelfRefusal.ALREADY;
            // what is missing may still be added before the goods come: they look again
            case LATER -> c.archived() ? SupplyShelfRefusal.ARCHIVED : c.active() || plan == ShelfPlan.State.LATER ? SupplyShelfRefusal.ALREADY
                    : coming > 0 ? null : SupplyShelfRefusal.NOTHING_COMES;
            case KEEP_HIDDEN -> c.active() || plan == ShelfPlan.State.KEEP_HIDDEN ? SupplyShelfRefusal.ALREADY : null;
            case UNDECIDED -> plan == ShelfPlan.State.LATER || plan == ShelfPlan.State.KEEP_HIDDEN ? null : SupplyShelfRefusal.NOT_DECIDED;
        };
    }

    private static void requireAllowed(List<SupplyShelfCard> cards, SupplyShelfAction action) {
        List<SupplyShelfCard> refused = cards.stream().filter(c -> c.refused().containsKey(action)).toList();
        if (!refused.isEmpty()) {
            boolean incomplete = refused.stream().allMatch(c -> c.refused().get(action) == SupplyShelfRefusal.INCOMPLETE);
            throw new DomainException.Conflict(incomplete ? SupplyError.CARD_INCOMPLETE : SupplyError.CATALOG_CHANGED).withDetails(Map.of("cards", refused));
        }
    }

    /** Hidden goods cannot be ordered, so nobody can be left waiting for them: the people are told, or the card stays. */
    private static Set<SupplyQueueAction> choices(List<SupplyShelfCard> cards, SupplyShelfAction action) {
        return action == SupplyShelfAction.HIDE && people(cards) > 0 ? Set.of(SupplyQueueAction.CLOSE) : Set.of();
    }

    private static int people(List<SupplyShelfCard> cards) {
        return cards.stream().mapToInt(SupplyShelfCard::people).sum();
    }

    private SupplyShelfPreview preview(List<SupplyShelfCard> cards, SupplyShelfAction action) {
        Instant expires = clock.instant().plus(ReceiptTokens.LIFE);
        boolean possible = cards.stream().noneMatch(c -> c.refused().containsKey(action));
        return new SupplyShelfPreview(possible ? tokens.token(state(cards, action), expires) : null, expires, cards,
                action == SupplyShelfAction.HIDE ? people(cards) : 0, choices(cards, action));
    }

    /** What the decision stands on; a unit sold meanwhile changes nothing, the last one does. */
    private static String state(List<SupplyShelfCard> cards, SupplyShelfAction action) {
        return "shelf|" + action + "|" + cards.stream().map(c -> List.of(c.productId(), c.active(), c.archived(), c.priceMinor(), c.free() > 0, c.people(),
                c.held(), c.missing(), c.refused().containsKey(action))).toList();
    }
}
