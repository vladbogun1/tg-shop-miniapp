package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxHead;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxResult;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyCount;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyDecision;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPosted;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPutAside;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplySheet;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplySheetMark;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplySheetRow;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts.Counted;
import com.maxsolch.shop.procurement.domain.receiving.BoxResult;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Decision;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * «Приехала коробка»: opening it and counting what is inside. The person counts blind — the program never says how many should be
 * there. Any admin may do it.
 */
@Service
public class SupplyBoxes {

    private static final int UNITS_MAX = 9_999;
    private static final int TITLE_MAX = 255;
    private static final int KEY_MAX = 80;

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final SupplyBoxRepository boxes;
    private final SupplyLineRepository lines;
    private final BoxGoods goods;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    private final SupplyAccess access;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyBoxes(SupplyCommands commands, SupplyRepository supplies, SupplyBoxRepository boxes, SupplyLineRepository lines, BoxGoods goods,
                       CurrentActor actor, AdminDirectory admins, SupplyAccess access, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.supplies = supplies;
        this.boxes = boxes;
        this.lines = lines;
        this.goods = goods;
        this.actor = actor;
        this.admins = admins;
        this.access = access;
        this.json = json;
        this.clock = clock;
    }

    /** @param receivedAt null — now */
    public SupplyMutation open(long id, UUID key, Long version, Instant receivedAt) {
        return commands.run(id, new Command(key, version, "BOX_OPEN", receivedAt), s -> open(s, receivedAt));
    }

    /** Only one box is counted at a time: the second «Приехала коробка» leads to the same one. */
    Outcome open(Supply s, Instant receivedAt) {
        requireExpecting(s);
        List<SupplyBox> own = boxes.findBySupplyIdOrderByBoxNo(s.getId());
        if (own.stream().anyMatch(b -> b.getState() == SupplyBox.State.COUNTING)) {
            return Outcome.same();
        }
        List<SupplyLine> goods = own(s.getId());
        if (goods.stream().noneMatch(l -> l.waiting() > 0)) {
            throw new DomainException.Conflict(SupplyError.NO_EXPECTED_LINES);
        }
        if (goods.stream().anyMatch(l -> l.getNetUahMinor() == null)) {       // the old screen let an order be fixed without a price or a rate
            throw new DomainException.Conflict(SupplyError.OPEN_QUESTIONS).withDetails(Map.of("blockers", List.of(ReviewResult.Blocker.MONEY)));
        }
        Instant now = clock.instant();
        if (receivedAt != null && receivedAt.isAfter(now)) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        int no = own.isEmpty() ? 1 : own.getLast().getBoxNo() + 1;
        boxes.save(SupplyBox.open(s.getId(), no, actor.userId(), receivedAt == null ? now : receivedAt, json.write(start(own, goods)),
                json.write(Discrepancies.NONE)));
        return Outcome.of(SupplyChange.note(String.valueOf(no)));
    }

    /** A box that was taken back is most likely the one opened now: what was counted in it is still there. */
    private BoxCounts start(List<SupplyBox> before, List<SupplyLine> own) {
        if (before.isEmpty() || before.getLast().getState() != SupplyBox.State.REVERSED) {
            return BoxCounts.EMPTY;
        }
        return json.read(before.getLast().getCounts(), BoxCounts.class).markedOnly(own.stream().map(SupplyLine::getId).collect(Collectors.toSet()));
    }

    private void requireExpecting(Supply s) {
        boolean expecting = s.getPhase() == Supply.Phase.FIXED || s.getPhase() == Supply.Phase.PARTIAL;
        if (!expecting) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }

    public SupplyMutation count(long id, long box, UUID key, Long version, SupplyCount c) {
        return change(id, box, new Command(key, version, "BOX_COUNT", List.of(box, c)), (s, b) -> {
            BoxCounts before = json.read(b.getCounts(), BoxCounts.class);
            String goods = goodsOf(c);
            String was = before.said(goods);
            if (!was.equals(Objects.requireNonNullElse(c.expected(), ""))) {
                throw new DomainException.Conflict(SupplyError.VALUE_CHANGED).withDetails(Map.of("current", was));
            }
            BoxCounts now = before.with(goods, c.counted() == null ? null : counted(c, own(s.getId())));
            if (now.equals(before)) {
                return Outcome.same();
            }
            b.counted(actor.userId(), json.write(now));
            return Outcome.of(SupplyChange.note(c.goods()));
        });
    }

    private String goodsOf(SupplyCount c) {
        String key = c.goods() == null ? "" : c.goods();
        if (key.isEmpty() || key.length() > KEY_MAX) {
            throw new DomainException.BadRequest(SupplyError.PRODUCT_GONE);
        }
        if (!BoxCounts.unknown(key)) {
            goods.requireSold(key);
        } else if (c.counted() != null && (c.title() == null || c.title().isBlank() || c.title().length() > TITLE_MAX)) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return key;
    }

    private static Counted counted(SupplyCount c, List<SupplyLine> own) {
        int damaged = c.damaged() == null ? 0 : c.damaged();
        Map<Long, Integer> marked = c.marked() == null ? Map.of() : c.marked();
        boolean right = units(c.counted()) && (c.again() == null || units(c.again())) && damaged >= 0 && damaged <= c.counted()
                && marked.values().stream().allMatch(n -> n != null && units(n)) && marked.values().stream().mapToInt(n -> n).sum() <= c.counted();
        if (!right) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
        if (!marked.isEmpty() && !own.stream().filter(l -> l.product() != null && BoxGoods.key(l).equals(c.goods())).map(SupplyLine::getId)
                .collect(Collectors.toSet()).containsAll(marked.keySet())) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return new Counted(BoxCounts.unknown(c.goods()) ? c.title().strip() : null, c.counted(), c.again(), damaged, marked);
    }

    private static boolean units(int n) {
        return n >= 0 && n <= UNITS_MAX;
    }

    /** The box was opened by mistake. Nothing of it was on the shelf yet. */
    public SupplyMutation giveUp(long id, long box, UUID key, Long version, String reason) {
        String why = SupplyReason.required(reason);
        return change(id, box, new Command(key, version, "BOX_VOID", List.of(box, why)), (s, b) -> {
            b.givenUp();
            return Outcome.of(SupplyChange.note(String.valueOf(b.getBoxNo()))).because(why);
        });
    }

    /** A command on the box that is being counted. */
    SupplyMutation change(long id, long box, Command c, BiFunction<Supply, SupplyBox, Outcome> work) {
        return commands.run(id, c, s -> {
            SupplyBox b = counting(id, box);
            SupplyDiscrepancies.requireAccounting(s);         // the last expected unit may have been found among the things put aside meanwhile
            return work.apply(s, b);
        });
    }

    SupplyBox counting(long id, long box) {
        SupplyBox b = one(id, box);
        if (b.getState() != SupplyBox.State.COUNTING) {
            throw new DomainException.Conflict(SupplyError.BOX_CLOSED).withDetails(Map.of("state", b.getState()));
        }
        return b;
    }

    /** A box that is on the shelf. */
    SupplyBox posted(long id, long box) {
        SupplyBox b = one(id, box);
        if (b.getState() != SupplyBox.State.POSTED) {
            throw new DomainException.Conflict(SupplyError.BOX_CLOSED).withDetails(Map.of("state", b.getState()));
        }
        return b;
    }

    private SupplyBox one(long id, long box) {
        if (supplies.findById(id).filter(s -> !s.deleted()).isEmpty()) {
            throw new DomainException.NotFound(SupplyError.NOT_FOUND);
        }
        return boxes.findById(box).filter(b -> b.getSupplyId() == id).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    long batchOf(long id) {
        return supplies.findById(id).orElseThrow().getBatchId();
    }

    List<SupplyLine> own(long supplyId) {
        return lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(supplyId).stream()
                .filter(l -> l.getState() == SupplyLine.State.ACTIVE && l.getProductId() != null && l.getQtyOrdered() != null).toList();
    }

    // ---------------------------------------------------------------- reading

    @Transactional(readOnly = true)
    public SupplySheet sheet(long id, long box) {
        SupplyBox b = counting(id, box);
        BoxCounts all = json.read(b.getCounts(), BoxCounts.class);
        Map<String, Counted> counts = all.goods();
        Map<String, List<SupplyLine>> ordered = own(id).stream().collect(Collectors.groupingBy(BoxGoods::key, LinkedHashMap::new, Collectors.toList()));
        List<String> keys = Stream.concat(ordered.entrySet().stream().filter(e -> e.getValue().stream().anyMatch(l -> l.waiting() > 0))
                .map(Map.Entry::getKey), counts.keySet().stream()).distinct().toList();
        Map<String, Face> faces = goods.faces(keys);
        List<SupplySheetRow> rows = new ArrayList<>();
        for (String k : keys) {
            Counted c = counts.get(k);
            List<SupplyLine> own = ordered.getOrDefault(k, List.of());
            Face f = faces.getOrDefault(k, new Face(c == null ? null : c.title(), null, null));
            rows.add(new SupplySheetRow(k, f.title(), f.variant(), f.picture(), own.stream().map(SupplyBoxes::words).distinct().toList(),
                    c == null ? null : c.counted(), c == null ? null : c.again(), c == null ? 0 : c.damaged(), marks(own, c), all.said(k)));
        }
        return new SupplySheet(String.valueOf(box), supplies.findById(id).orElseThrow().getVersion(), b.getBoxNo(), b.getReceivedAt(), rows);
    }

    private static List<SupplySheetMark> marks(List<SupplyLine> own, Counted c) {
        List<SupplyLine> waiting = own.stream().filter(l -> l.waiting() > 0).toList();
        return waiting.size() < 2 ? List.of()
                : waiting.stream().map(l -> new SupplySheetMark(String.valueOf(l.getId()), words(l), c == null ? null : c.marked().get(l.getId()))).toList();
    }

    private static String words(SupplyLine l) {
        return Stream.of(l.getTitleOriginal(), l.getVariantOriginal()).filter(w -> w != null && !w.isBlank()).collect(Collectors.joining(" · "));
    }

    @Transactional(readOnly = true)
    public SupplyBoxResult result(long id, long box) {
        SupplyBox b = one(id, box);
        BoxResult done = result(b);
        Discrepancies aside = json.read(b.getDiscrepancies(), Discrepancies.class);
        Map<String, Face> faces = goods.faces(Stream.of(done.goods().stream().map(BoxResult.Posted::goods), aside.items().stream().map(Discrepancies.Item::goods),
                aside.decisions().stream().map(Decision::goods).filter(Objects::nonNull)).flatMap(Function.identity()).toList());
        return new SupplyBoxResult(String.valueOf(box), b.getBoxNo(), b.getState(), b.getReceivedAt(), b.getPostedAt(),
                b.getPostedBy() == null ? null : admins.displayName(b.getPostedBy()).orElse(null),
                done.goods().stream().map(p -> {
                    Face f = faces.getOrDefault(p.goods(), new Face(null, null, null));
                    return new SupplyPosted(p.goods(), f.title(), f.variant(), f.picture(), p.accepted(), p.damaged(), p.waiting(), p.stockBefore(),
                            p.stockAfter(), p.before().priceMinor(), p.after().priceMinor(), p.after().compareAtMinor(), p.heldPeople(), p.heldQty(),
                            p.notified(), Boolean.TRUE.equals(p.shown()));
                }).toList(),
                aside.items().stream().map(i -> putAside(i, aside, faces)).toList());
    }

    private SupplyPutAside putAside(Discrepancies.Item i, Discrepancies all, Map<String, Face> faces) {
        Face f = faces.getOrDefault(i.goods(), new Face(i.title(), null, null));
        Discrepancies.Left left = all.left(i);
        return new SupplyPutAside(i.id(), i.goods(), f.title(), f.variant(), f.picture(), i.kind(), i.qty(), i.damaged(), i.again(), all.counted(i),
                left.whole(), left.damaged(), all.decisions().stream().filter(d -> d.item() == i.id()).map(d -> {
                    Face g = d.goods() == null ? new Face(null, null, null) : faces.getOrDefault(d.goods(), new Face(null, null, null));
                    return new SupplyDecision(d.id(), d.action(), d.qty(), d.damaged(), d.goods(), g.title(), g.variant(),
                            d.after() == null ? null : Long.valueOf(d.after().priceMinor()), note(d), admins.displayName(d.by()).orElse(null), d.at(), !d.live());
                }).toList());
    }

    /** Why goods were bought besides the order, or for how much more, is said in the words of those who see the money. */
    private String note(Decision d) {
        return d.action().bought() || d.action() == Discrepancies.Action.REPLACEMENT ? access.finance() ? d.note() : null : d.note();
    }

    List<SupplyBoxHead> heads(long supplyId) {
        return boxes.findBySupplyIdOrderByBoxNo(supplyId).stream().map(b -> {
            List<BoxResult.Posted> done = result(b).goods();
            return new SupplyBoxHead(String.valueOf(b.getId()), b.getBoxNo(), b.getState(), b.getReceivedAt(), b.getPostedAt(),
                    done.stream().mapToInt(BoxResult.Posted::accepted).sum(), done.stream().mapToInt(BoxResult.Posted::damaged).sum(),
                    b.getState() == SupplyBox.State.POSTED ? json.read(b.getDiscrepancies(), Discrepancies.class).openUnits() : 0);
        }).toList();
    }

    private BoxResult result(SupplyBox b) {
        return b.getResult() == null ? new BoxResult(1, null) : json.read(b.getResult(), BoxResult.class);
    }
}
