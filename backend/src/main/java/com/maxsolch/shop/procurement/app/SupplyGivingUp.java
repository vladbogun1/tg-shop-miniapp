package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyCancelPreview;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyCancelRow;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** What giving up some lines of a fixed order means for the supply and for the people waiting for the goods. */
@Component
class SupplyGivingUp {

    /** @param waiting people without units, {@code queue} — changes with anything in the queue */
    private record Goods(String key, int units, int waiting, int held, boolean elsewhere, String queue) {

        boolean orphans() {
            return !elsewhere && waiting > 0;
        }
    }

    /** @param whole nothing came and nothing is left to wait for: the supply itself is cancelled */
    record Loss(List<SupplyLine> lines, boolean whole, List<Goods> goods, Set<SupplyQueueAction> choices) {

        int people() {
            return goods.stream().filter(Goods::orphans).mapToInt(Goods::waiting).sum();
        }

        private String state() {
            return "cancel|" + whole + "|" + choices + "|" + lines.stream().map(l -> l.getId() + ":" + l.waiting()).toList() + "|" + goods;
        }
    }

    private final SupplyBoxes boxes;
    private final SupplyBoxRepository store;
    private final BatchCatalog catalog;
    private final SupplyBatchStore batches;
    private final BatchQueue queue;
    private final Products products;
    private final BoxGoods names;
    private final ReceiptTokens tokens;
    private final SettingsService settings;
    private final Clock clock;

    SupplyGivingUp(SupplyBoxes boxes, SupplyBoxRepository store, BatchCatalog catalog, SupplyBatchStore batches, BatchQueue queue, Products products,
                   BoxGoods names, ReceiptTokens tokens, SettingsService settings, Clock clock) {
        this.boxes = boxes;
        this.store = store;
        this.catalog = catalog;
        this.batches = batches;
        this.queue = queue;
        this.products = products;
        this.names = names;
        this.tokens = tokens;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * @param lineIds empty — everything that has not come
     * @param lock    nobody may change the queues until the end of the transaction
     */
    Loss of(Supply s, Collection<Long> lineIds, boolean lock) {
        if (!s.getPhase().expected()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        requireNoOpenBox(s.getId());
        List<SupplyLine> own = boxes.own(s.getId());
        List<SupplyLine> waiting = own.stream().filter(l -> l.waiting() > 0).toList();
        List<SupplyLine> lost = lineIds.isEmpty() ? waiting : waiting.stream().filter(l -> lineIds.contains(l.getId())).toList();
        if (lost.isEmpty() || !lineIds.isEmpty() && lost.size() != Set.copyOf(lineIds).size()) {
            throw new DomainException.Conflict(SupplyError.NO_EXPECTED_LINES);
        }
        boolean whole = lost.size() == waiting.size() && own.stream().allMatch(l -> l.getQtyReceived() + l.getQtyReplaced() == 0);
        Set<String> still = catalog.onTheWay().stream().filter(c -> !c.batch().getId().equals(s.getBatchId()))
                .map(c -> Lines.key(c.productId(), c.variantId())).collect(Collectors.toSet());
        waiting.stream().filter(l -> !lost.contains(l)).forEach(l -> still.add(Lines.key(l.getProductId(), l.getVariantId())));
        List<Goods> goods = goods(lost, still, lock);
        Set<SupplyQueueAction> choices = goods.stream().noneMatch(Goods::orphans) ? Set.of()
                : settings.getBool(ProcurementSettings.PREORDER_ANY_PRODUCT) ? EnumSet.allOf(SupplyQueueAction.class) : EnumSet.of(SupplyQueueAction.CLOSE);
        return new Loss(lost, whole, goods, choices);
    }

    void requireNoOpenBox(long supplyId) {
        if (store.findBySupplyIdOrderByBoxNo(supplyId).stream().anyMatch(b -> b.getState() == SupplyBox.State.COUNTING)) {
            throw new DomainException.Conflict(SupplyError.BOX_OPEN);
        }
    }

    private List<Goods> goods(List<SupplyLine> lost, Set<String> still, boolean lock) {
        Map<String, List<SupplyLine>> byGoods = lost.stream().collect(Collectors.groupingBy(BoxGoods::key, TreeMap::new, Collectors.toList()));
        if (lock) {
            lost.stream().map(l -> l.product().toString()).distinct().sorted()
                    .forEach(p -> products.findByIdForUpdate(UuidUtil.toBytes(java.util.UUID.fromString(p))));
        }
        Map<String, long[]> queues = queue.waitingByLine();
        List<Goods> out = new ArrayList<>();
        byGoods.forEach((key, own) -> {
            SupplyLine l = own.getFirst();
            String line = Lines.key(l.getProductId(), l.getVariantId());
            BatchQueue.Standing now = queue.standing(l.getProductId(), l.getVariantId(), lock);
            int all = queues.containsKey(line) ? (int) queues.get(line)[0] : 0;
            out.add(new Goods(key, own.stream().mapToInt(SupplyLine::waiting).sum(), Math.max(0, all - now.heldPeople()), now.heldPeople(),
                    still.contains(line), now.state()));
        });
        return out;
    }

    SupplyCancelPreview preview(Supply s, Loss loss) {
        Map<String, Face> faces = names.faces(loss.goods.stream().map(Goods::key).toList());
        Instant expires = clock.instant().plus(ReceiptTokens.LIFE);
        return new SupplyCancelPreview(tokens.token(loss.state(), expires), expires, loss.whole, loss.goods.stream().map(g -> {
            Face f = faces.getOrDefault(g.key, new Face(null, null, null));
            return new SupplyCancelRow(g.key, f.title(), f.variant(), f.picture(), g.units, g.waiting, g.held, g.elsewhere);
        }).toList(), loss.people(), loss.choices, loss.whole && batches.paid(s.getBatchId()));
    }

    void requireSeen(Supply s, Loss loss, String token, SupplyQueueAction action) {
        if (!tokens.good(token, loss.state())) {
            throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", preview(s, loss)));
        }
        if (!loss.choices.isEmpty() && (action == null || !loss.choices.contains(action))) {
            throw new DomainException.Conflict(SupplyError.QUEUE_CHOICE_REQUIRED).withDetails(Map.of("choices", loss.choices));
        }
    }

    /** Units already kept for people stay theirs; whoever waits for goods that still come from somewhere is not told anything. */
    void tell(Loss loss, SupplyQueueAction action, Instant now) {
        List<byte[][]> gone = loss.goods.stream().filter(Goods::orphans).map(g -> Choice.parse(g.key))
                .map(c -> new byte[][]{UuidUtil.toBytes(c.productId()), c.variantId() == null ? null : UuidUtil.toBytes(c.variantId())}).toList();
        if (!gone.isEmpty()) {
            queue.onBatchCancelled(gone, action == SupplyQueueAction.CLOSE, now);
        }
    }
}
