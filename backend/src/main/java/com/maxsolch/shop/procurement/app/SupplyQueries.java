package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopVariant;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxHead;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAmount;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAsk;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyOrder;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyOrderMoney;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPicture;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPlace;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPrice;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyProof;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyReadState;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyShopCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyClosed;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplySums;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyEdit.Target;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyMerge;
import com.maxsolch.shop.procurement.domain.evidence.Feature;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.Proof;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.reading.PageStrips;
import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Pass;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** One supply as the screen shows it. Everything was computed when it was written: opening the page changes and recounts nothing. */
@Service
public class SupplyQueries {

    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final ProcurementCatalog catalog;
    private final SupplyFields fields;
    private final SupplyAccess access;
    private final AdminDirectory admins;
    private final SupplyCardValues newCards;
    private final SupplyBoxes boxes;
    private final PreorderBatchRepository batches;
    private final SupplyTies ties;
    private final SupplyNext next;
    private final SupplyRestarts restarts;
    private final SupplyJson json;

    public SupplyQueries(SupplyRepository supplies, SupplyDocumentRepository documents, SupplyLineRepository lines, ProcurementCatalog catalog,
                         SupplyFields fields, SupplyAccess access, AdminDirectory admins, SupplyCardValues newCards, SupplyBoxes boxes,
                         PreorderBatchRepository batches, SupplyTies ties, SupplyNext next, SupplyRestarts restarts, SupplyJson json) {
        this.supplies = supplies;
        this.documents = documents;
        this.lines = lines;
        this.catalog = catalog;
        this.fields = fields;
        this.access = access;
        this.admins = admins;
        this.newCards = newCards;
        this.boxes = boxes;
        this.batches = batches;
        this.ties = ties;
        this.next = next;
        this.restarts = restarts;
        this.json = json;
    }

    /** What the parts of the page have in common. */
    private record Spot(SupplyDetails details, boolean finance, Map<UUID, ShopCard> cards, Map<UUID, String> pictures, Map<String, Shown> strips,
                        SupplyTies.Ties ties) {
    }

    private record Shown(long documentId, Strip strip) {
    }

    @Transactional(readOnly = true)
    public SupplyView one(long id) {
        Supply s = supplies.findById(id).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
        boolean finance = access.finance();
        List<SupplyDocument> docs = documents.findBySupplyIdOrderById(id);
        List<SupplyLine> all = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(id);
        Map<Long, List<SupplyLine>> byDocument = all.stream().collect(Collectors.groupingBy(SupplyLine::getDocumentId));
        Spot p = page(docs, all, d, finance);
        PreorderBatch batch = s.getBatchId() == null ? null : batches.findById(s.getBatchId()).orElse(null);
        List<SupplyBoxHead> heads = boxes.heads(id);
        Map<String, String> rates = new TreeMap<>();
        if (finance) {
            docs.stream().map(SupplyDocument::getCurrency).filter(c -> c != null && !"UAH".equals(c)).forEach(c -> rates.put(c, SupplyFields.rate(d, c)));
        }
        return new SupplyView(String.valueOf(id), s.getVersion(), s.getReadRev(), s.getPhase(), s.getTransport(), s.getTitle(),
                next.of(s, d, batch, heads, all, finance), Set.copyOf(d.blockers()), sums(all, finance),
                fields.of(Target.SUPPLY, finance, e -> SupplyFields.supply(e, s, d)), rates,
                docs.stream().map(x -> order(x, byDocument.getOrDefault(x.getId(), List.of()), p)).toList(),
                newCards.of(d, all, p.cards.values(), finance), d.questions().stream().map(q -> ask(q, p)).toList(),
                d.said().aside().stream().anyMatch(a -> finance || !a.field().money()), restarts.of(s, d, docs, finance), heads,
                batch == null ? null : SupplyDelivery.known(d, batch), SupplyPreorder.terms(s, batch), closings(d), text(s.getMergedInto()),
                d.merges().stream().filter(SupplyMerge::live).map(m -> text(m.supply())).toList(), s.getBatchId() == null ? null : String.valueOf(s.getBatchId()),
                s.getOwnerId() == null ? null : admins.displayName(s.getOwnerId()).orElse(null), s.deleted(), !s.deleted() && access.mayChange(s),
                finance, s.getCreatedAt(), s.getUpdatedAt());
    }

    private List<SupplyClosed> closings(SupplyDetails d) {
        return d.closings().stream().map(c -> new SupplyClosed(c.id(),
                c.units().entrySet().stream().collect(Collectors.toMap(e -> String.valueOf(e.getKey()), Map.Entry::getValue)), c.reason(),
                c.by() == null ? null : admins.displayName(c.by()).orElse(null), c.at(), !c.live(), c.lost())).toList();
    }

    static SupplySums sums(List<SupplyLine> all, boolean finance) {
        List<SupplyLine> goods = all.stream().filter(l -> l.getState() == SupplyLine.State.ACTIVE).toList();
        boolean known = finance && !goods.isEmpty() && goods.stream().allMatch(l -> l.getNetUahMinor() != null);
        return new SupplySums(goods.size(), goods.stream().mapToInt(l -> l.getQtyOrdered() == null ? 0 : l.getQtyOrdered()).sum(),
                goods.stream().mapToInt(l -> l.getQtyReceived() + l.getQtyReplaced()).sum(),
                known ? goods.stream().mapToLong(SupplyLine::getNetUahMinor).sum() : null);
    }

    private Spot page(List<SupplyDocument> docs, List<SupplyLine> all, SupplyDetails d, boolean finance) {
        Map<UUID, ShopCard> cards = catalog.all().stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));
        Set<UUID> shown = all.stream().flatMap(l -> {
            LineProof p = json.read(l.getProof(), LineProof.class);
            return Stream.concat(Stream.of(l).map(SupplyLine::product), Stream.concat(p.fit().stream(), p.near().stream()).map(LineProof.Card::productId));
        }).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, Shown> strips = new HashMap<>();
        docs.forEach(x -> PageStrips.of(json.read(x.getFileManifest(), SupplyPages.class)).forEach(t -> strips.put(t.pageId(), new Shown(x.getId(), t))));
        return new Spot(d, finance, cards, catalog.pictures(shown), strips, ties.of(all));
    }

    private SupplyOrder order(SupplyDocument x, List<SupplyLine> own, Spot p) {
        OrderEvidence v = json.read(x.getEvidence(), OrderEvidence.class);
        Map<SupplyEdit, String> values = v.key() != null
                ? fields.of(Target.DOCUMENT, p.finance, e -> fields.document(e, x)) : new EnumMap<>(SupplyEdit.class);
        values.putAll(fields.of(Target.UPLOAD, p.finance, e -> SupplyFields.upload(p.details, x.getId())));
        SupplyOrderMoney money = !p.finance ? null : new SupplyOrderMoney(x.getCurrency(),
                x.getFxRate() == null ? null : x.getFxRate().stripTrailingZeros().toPlainString(), x.getGoodsMinor(), x.getFreightMinor(), x.getPayableMinor(),
                v.amounts().stream().map(a -> new SupplyAmount(a.kind().name(), a.text(), a.amountMinor(), a.belongs())).toList(), v.problems());
        return new SupplyOrder(String.valueOf(x.getId()), x.getState(), values, proofs(v.proofs(), p), money, v.twin() == null ? null : v.twin().toString(),
                json.read(x.getFileManifest(), SupplyPages.class).pages().stream()
                        .map(f -> new SupplyPicture(String.valueOf(f.fileId()), f.name(), f.turnedWidth(), f.turnedHeight())).toList(),
                reading(x), own.stream().map(l -> position(l, p)).toList());
    }

    private SupplyReadState reading(SupplyDocument x) {
        Readings all = json.read(x.getReadings(), Readings.class);
        ReadingRound r = all.latest();
        return r == null ? null : new SupplyReadState(!r.ended(), r.looksDone(), r.passes().size(), r.end(),
                r.passes().stream().map(Pass::reason).filter(Objects::nonNull).collect(Collectors.toSet()), all.next() != null && all.next().ended());
    }

    private SupplyPosition position(SupplyLine l, Spot p) {
        LineProof proof = json.read(l.getProof(), LineProof.class);
        LineBasis basis = json.read(l.getFacts(), LineBasis.class);
        SupplyPrice price = !p.finance ? null
                : new SupplyPrice(l.getUnitFxMinor(), l.getGrossFxMinor(), l.getDiscountFxMinor(), l.getNetFxMinor(), l.getNetUahMinor());
        return new SupplyPosition(String.valueOf(l.getId()), l.getSourceKey(), l.getState(), l.getTitleOriginal(), l.getTitleRu(), l.getVariantOriginal(),
                l.getVariantRu(), l.getQtyOrdered(), l.getQtyReceived(), l.getQtyReplaced(), l.getQtyClosed(), price, l.getLink(),
                l.product() == null ? null : card(l.product(), l.variant(), Set.of(), true, p), cards(proof.fit(), p), cards(proof.near(), p), proof.fresh(),
                proofs(proof.proofs(), p), basis.places().stream().map(x -> place(x, p)).filter(Objects::nonNull).toList(),
                fields.of(Target.LINE, p.finance, e -> SupplyFields.line(e, l, p.details, basis)), text(p.ties.from().get(l.getId())), text(p.ties.to().get(l.getId())));
    }

    private static String text(Long id) {
        return id == null ? null : id.toString();
    }

    private static List<SupplyShopCard> cards(List<LineProof.Card> all, Spot p) {
        return all.stream().map(c -> card(c.productId(), c.variantId(), c.missing(), c.close(), p)).filter(Objects::nonNull).toList();
    }

    /** null — the card is deleted. */
    private static SupplyShopCard card(UUID product, UUID variant, Set<Feature> missing, boolean close, Spot p) {
        ShopCard c = p.cards.get(product);
        if (c == null) {
            return null;
        }
        return shopCard(c, variant, p.pictures.get(product), missing, close);
    }

    static SupplyShopCard shopCard(ShopCard c, UUID variant, String picture, Set<Feature> missing, boolean close) {
        ShopVariant v = c.variants().stream().filter(x -> x.id().equals(variant)).findFirst().orElse(null);
        return new SupplyShopCard(Known.key(c.id(), variant), c.id().toString(), variant == null ? null : variant.toString(), c.title(),
                v == null ? null : v.name(), picture, c.priceMinor(), c.compareAtMinor(), c.active(), c.archived(),
                v == null ? c.stock() : v.stock(), missing, close);
    }

    /** Two readings of a price are both a price: they are shown only with the finance right. */
    private static Map<Field, SupplyProof> proofs(Map<Field, Proof> all, Spot p) {
        Map<Field, SupplyProof> out = new TreeMap<>();
        all.forEach((f, x) -> out.put(f, new SupplyProof(x.status(), x.rule(), p.finance || !f.money() ? x.conflicts() : List.of())));
        return out;
    }

    private static SupplyAsk ask(Question q, Spot p) {
        boolean hidden = q.field().money() && !p.finance;
        List<SupplyPlace> places = q.places().stream().map(x -> place(x, p)).filter(Objects::nonNull).toList();
        return hidden ? new SupplyAsk(q.id(), q.basis(), q.code(), q.scope(), q.field(), true, null, null, q.answer(), List.of(), places, null)
                : new SupplyAsk(q.id(), q.basis(), q.code(), q.scope(), q.field(), false, q.reason(), q.prompt(), q.answer(), q.choices(), places,
                q.consequence());
    }

    /** The readers see strips of a long picture; the screen shows the whole of it. */
    private static SupplyPlace place(Question.Place x, Spot p) {
        Shown at = x.pageId() == null ? null : p.strips.get(x.pageId());
        if (at == null || x.box() == null) {
            return null;
        }
        Strip t = at.strip;
        int height = t.bottom() - t.top();
        return new SupplyPlace(String.valueOf(at.documentId), String.valueOf(t.fileId()), x.box().left() * 10, t.top() + x.box().top() * height / 1000,
                x.box().right() * 10, t.top() + x.box().bottom() * height / 1000);
    }
}
