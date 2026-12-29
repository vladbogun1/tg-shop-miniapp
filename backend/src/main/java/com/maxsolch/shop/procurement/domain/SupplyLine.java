package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.PrintedLine.Sums;
import com.maxsolch.shop.procurement.domain.PrintedLine.Words;
import com.maxsolch.shop.procurement.domain.evidence.LineParts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One position of a supplier's order: the words of the document, the card of the shop it means, how many and for how
 * much. While the supply is a draft the review writes it anew; once the order is fixed only receiving and corrections do.
 */
@Getter
@Entity
@Table(name = "supply_lines")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SupplyLine {

    /** SKIPPED — not goods for the shop; NOT_IN_DOCUMENT — a newer reading no longer has it. */
    public enum State { ACTIVE, SKIPPED, NOT_IN_DOCUMENT, SPLIT, CANCELLED }

    /** Which card it is: chosen, to be created, not chosen yet, or carried over from the old screen. */
    public enum Link { CHOSEN, NEW, OPEN, LEGACY }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "supply_id", nullable = false)
    private long supplyId;

    @Column(name = "document_id", nullable = false)
    private long documentId;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "origin_line_id")
    private Long originLineId;

    @Column(name = "legacy_item_id", updatable = false)
    private Long legacyItemId;

    @Column(name = "source_key", nullable = false, length = 96)
    private String sourceKey;

    @Column(name = "position_no", nullable = false)
    private int positionNo;

    @Column(name = "title_original", columnDefinition = "TEXT")
    private String titleOriginal;

    @Column(name = "title_ru", columnDefinition = "TEXT")
    private String titleRu;

    @Column(name = "variant_original", columnDefinition = "TEXT")
    private String variantOriginal;

    @Column(name = "variant_ru", columnDefinition = "TEXT")
    private String variantRu;

    @Column(name = "product_id", columnDefinition = "BINARY(16)")
    private byte[] productId;

    @Column(name = "variant_id", columnDefinition = "BINARY(16)")
    private byte[] variantId;

    @Column(name = "qty_ordered")
    private Integer qtyOrdered;

    @Column(name = "qty_received", nullable = false)
    private int qtyReceived;

    @Column(name = "qty_replaced", nullable = false)
    private int qtyReplaced;

    @Column(name = "qty_closed", nullable = false)
    private int qtyClosed;

    /** Of the ordered ones: not on the paper, a correction has added them. */
    @Column(name = "qty_grown", nullable = false)
    private int qtyGrown;

    @Column(name = "unit_fx_minor")
    private Long unitFxMinor;

    @Column(name = "gross_fx_minor")
    private Long grossFxMinor;

    @Column(name = "discount_fx_minor", nullable = false)
    private long discountFxMinor;

    @Column(name = "net_fx_minor")
    private Long netFxMinor;

    @Column(name = "net_uah_minor")
    private Long netUahMinor;

    @Column(name = "weight_g")
    private Integer weightG;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "memory_key", length = 32)
    private byte[] memoryKey;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "match_state", nullable = false, length = 16)
    private Link link;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "line_state", nullable = false, length = 16)
    private State state;

    @Column(name = "facts", nullable = false, columnDefinition = "JSON")
    private String facts;

    @Column(name = "proof", nullable = false, columnDefinition = "JSON")
    private String proof;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** @param key the place of the line on the pictures: the next review finds the same line by it */
    public static SupplyLine of(long supplyId, long documentId, String key, Instant now) {
        SupplyLine l = new SupplyLine();
        l.supplyId = supplyId;
        l.documentId = documentId;
        l.sourceKey = key;
        l.link = Link.OPEN;
        l.state = State.ACTIVE;
        l.createdAt = now;
        return l;
    }

    /**
     * {@code count} units of this line starting with {@code from} as a line of their own. They keep the words, the card and the price of
     * every unit; this line says what the paper says and expects nothing itself.
     */
    public SupplyLine part(long supplyId, long documentId, String key, int from, int count, Instant now) {
        SupplyLine l = of(supplyId, documentId, key, now);
        l.parentId = id;
        l.originLineId = originLineId == null ? id : originLineId;
        Long gross = LineParts.sum(grossFxMinor, qtyOrdered, from, count);
        Long net = LineParts.sum(netFxMinor, qtyOrdered, from, count);
        l.reviewed(positionNo, State.ACTIVE, new Words(titleOriginal, titleRu, variantOriginal, variantRu),
                new Sums(count, unitFxMinor, gross, gross == null || net == null ? 0 : gross - net, net, LineParts.sum(netUahMinor, qtyOrdered, from, count)),
                facts, proof, now);
        l.link = link;
        l.productId = productId;
        l.variantId = variantId;
        l.weightG = weightG;
        l.memoryKey = memoryKey;
        return l;
    }

    /** Its units are expected by other lines, made with {@link #part}. */
    public void divided(Instant now) {
        if (state != State.ACTIVE || touched()) {
            throw new IllegalStateException("line " + id + " cannot be divided");
        }
        state = State.SPLIT;
        updatedAt = now;
    }

    public void wholeAgain(Instant now) {
        if (state != State.SPLIT) {
            throw new IllegalStateException("line " + id + " is not divided");
        }
        state = State.ACTIVE;
        updatedAt = now;
    }

    /** The whole order goes with another supply from now on. */
    public void movesTo(long supply, Instant now) {
        supplyId = supply;
        updatedAt = now;
    }

    /**
     * It was bought with the goods of another supply: from now on it is there, with everything that has happened to its units.
     *
     * @return what stays in the order it is printed on; saved after this line, then {@link #cameFrom} ties them
     */
    public SupplyLine goesTo(long supply, long document, Instant now) {
        SupplyLine left = of(supplyId, documentId, sourceKey, now);
        left.parentId = parentId;
        left.originLineId = originLineId;
        left.reviewed(positionNo, State.SPLIT, new Words(titleOriginal, titleRu, variantOriginal, variantRu),
                new Sums(qtyOrdered, unitFxMinor, grossFxMinor, discountFxMinor, netFxMinor, netUahMinor), facts, proof, now);
        left.link = link;
        left.productId = productId;
        left.variantId = variantId;
        left.weightG = weightG;
        supplyId = supply;
        documentId = document;
        updatedAt = now;
        return left;
    }

    public void cameFrom(SupplyLine left) {
        parentId = left.id;
        originLineId = left.originLineId == null ? left.id : left.originLineId;
    }

    /**
     * It is with the goods it was bought with again: back in the order it is printed on, instead of what was left there.
     *
     * @param left has {@link #madeRoom}
     */
    public void comesHome(SupplyLine left, long supply, long document, String key, Instant now) {
        movesTo(supply, now);
        documentId = document;
        sourceKey = key;
        positionNo = left.positionNo;
        parentId = left.parentId;
        originLineId = left.originLineId;
    }

    /** What was left in the order goes where the line has been, as a note that it was there. */
    public void madeRoom(SupplyLine line, Instant now) {
        movesTo(line.supplyId, now);
        documentId = line.documentId;
        sourceKey = "left|" + id;
        state = State.CANCELLED;
    }

    public void reviewed(int position, State state, Words w, Sums m, String facts, String proof, Instant now) {
        this.positionNo = position;
        this.state = state;
        this.titleOriginal = w.title();
        this.titleRu = w.titleRu();
        this.variantOriginal = w.variant();
        this.variantRu = w.variantRu();
        this.qtyOrdered = m.qty() == null || m.qty() < 1 ? null : m.qty();
        this.unitFxMinor = m.unit();
        this.grossFxMinor = m.gross();
        this.discountFxMinor = m.discount();
        this.netFxMinor = m.net();
        this.netUahMinor = m.netUah();
        this.facts = facts;
        this.proof = proof;
        this.updatedAt = now;
    }

    public void means(Link link, UUID product, UUID variant) {
        this.link = link;
        this.productId = UuidUtil.toBytes(product);
        this.variantId = UuidUtil.toBytes(variant);
    }

    /** The words of the supplier this line will be remembered by; null — the supplier is not known. */
    public void remembered(byte[] key) {
        this.memoryKey = key;
    }

    /** {@code units} of the line came, whole or broken. */
    public void received(int units, Instant now) {
        requireWaiting(units);
        qtyReceived += units;
        updatedAt = now;
    }

    /** Other goods were kept instead of {@code units} of the line. */
    public void replaced(int units, Instant now) {
        requireWaiting(units);
        qtyReplaced += units;
        updatedAt = now;
    }

    private void requireWaiting(int units) {
        if (units < 1 || units > waiting()) {
            throw new IllegalStateException("line " + id + ": " + units + " came, " + waiting() + " expected");
        }
    }

    /** Receipts of the line were taken back: the units are expected again. */
    public void expectedAgain(int received, int replaced, Instant now) {
        if (received < 0 || replaced < 0 || received > qtyReceived || replaced > qtyReplaced) {
            throw new IllegalStateException("line " + id + ": " + received + "+" + replaced + " back of " + qtyReceived + "+" + qtyReplaced);
        }
        qtyReceived -= received;
        qtyReplaced -= replaced;
        updatedAt = now;
    }

    /** {@code units} of the line will not come. */
    public void closed(int units, Instant now) {
        requireWaiting(units);
        qtyClosed += units;
        updatedAt = now;
    }

    /** They may come after all. */
    public void unclosed(int units, Instant now) {
        if (units < 1 || units > qtyClosed) {
            throw new IllegalStateException("line " + id + ": " + units + " back of " + qtyClosed);
        }
        qtyClosed -= units;
        updatedAt = now;
    }

    /**
     * The purchase was written down wrong. What the paper says stays: the unit and the sum before the discount.
     *
     * @param netFx null — the new sum is not from the paper, another rate does not change it
     */
    public void repriced(Long netFx, long netUah, Instant now) {
        netFxMinor = netFx;
        netUahMinor = netUah;
        updatedAt = now;
    }

    /** The supplier brought more than the paper says, each for the price of the rest: the units that have come keep their numbers and price. */
    public void grew(int units, Instant now) {
        if (units < 1 || netUahMinor == null) {
            throw new IllegalStateException("line " + id + ": " + units + " more");
        }
        netUahMinor += netUahMinor / qtyOrdered * units;
        netFxMinor = netFxMinor == null ? null : (Long) (netFxMinor + netFxMinor / qtyOrdered * units);
        qtyOrdered += units;
        updatedAt = now;
    }

    /** More has come than was ordered: a correction says so, and another one may take it back. */
    public void bought(int units, Instant now) {
        grew(units, now);
        qtyGrown += units;
    }

    /**
     * {@code units} have not come after all. Those a correction had added were not bought then: they have the last numbers.
     *
     * @param last the last number of a unit that has come
     * @return how many of them are gone from the order
     */
    public int neverCame(int units, int last, Instant now) {
        expectedAgain(units, 0, now);
        int gone = Math.max(0, Math.min(Math.min(units, qtyGrown), qtyOrdered - last));
        if (gone > 0) {
            netUahMinor -= netUahMinor / qtyOrdered * gone;
            netFxMinor = netFxMinor == null ? null : (Long) (netFxMinor - netFxMinor / qtyOrdered * gone);
            qtyOrdered -= gone;
            qtyGrown -= gone;
        }
        return gone;
    }

    /** Something has happened to its units: it cannot be cut or moved whole any more. */
    public boolean touched() {
        return qtyReceived + qtyReplaced + qtyClosed > 0;
    }

    /** The purchase was entered by mistake. */
    public void cancelled(Instant now) {
        if (qtyReceived + qtyReplaced > 0) {
            throw new IllegalStateException("line " + id + " has receipts");
        }
        state = State.CANCELLED;
        updatedAt = now;
    }

    /** Units the supplier still has to bring. */
    public int waiting() {
        return state != State.ACTIVE || qtyOrdered == null ? 0 : Math.max(0, qtyOrdered - qtyReceived - qtyReplaced - qtyClosed);
    }

    /** @param grams of one unit */
    public void weighs(int grams) {
        weightG = grams;
    }

    public UUID product() {
        return UuidUtil.toUuid(productId);
    }

    public UUID variant() {
        return UuidUtil.toUuid(variantId);
    }
}
