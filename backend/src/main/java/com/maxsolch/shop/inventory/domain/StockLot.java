package com.maxsolch.shop.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.Comparator;

/**
 * A lot of stock (V74), for money only: units leave in {@link #SALE_ORDER} — the old stock first, then the oldest
 * lot (FIFO). The shop still sells
 * from {@code products.stock}; the ledger keeps {@code Σ qtyLeft} equal to it.
 */
@Getter
@Setter
@Entity
@Table(name = "stock_lots")
public class StockLot {

    public enum Kind {
        /** On the shelf before the ledger existed; cost unknown unless typed later. */
        OPENING,
        /** An arrival of a batch line: cost = purchase × rate + share of the batch expenses. */
        BATCH,
        /** The admin raised the stock by hand. */
        MANUAL
    }

    /**
     * The order units leave the shelf: the old stock ({@link Kind#OPENING}) first — the owner sells it off before the
     * batches — then by arrival (ascending id). A part split off a lot keeps the place of the lot it came from.
     */
    public static final Comparator<StockLot> SALE_ORDER = Comparator
            .comparingInt((StockLot l) -> Kind.OPENING.name().equals(l.getKind()) ? 0 : 1)
            .thenComparing(StockLot::place)
            .thenComparing(StockLot::getId);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "product_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] productId;

    @Column(name = "variant_id", columnDefinition = "BINARY(16)")
    private byte[] variantId;

    @Column(name = "kind", nullable = false, length = 8)
    private String kind;

    @Column(name = "batch_item_id")
    private Long batchItemId;

    /** The receipt that put these units on the shelf; unique, so one receipt never makes two lots (V129). */
    @Column(name = "receipt_unit_id")
    private Long receiptUnitId;

    /** The lot this one was split from: it is sold in that lot's turn (V129); null = its own. */
    @Column(name = "fifo_origin_id")
    private Long fifoOriginId;

    @Column(name = "qty_in", nullable = false)
    private int qtyIn;

    @Column(name = "qty_left", nullable = false)
    private int qtyLeft;

    /** OPENING / MANUAL: the cost the admin typed, UAH kopecks per unit (null = unknown). */
    @Column(name = "unit_cost_minor")
    private Long unitCostMinor;

    /** OPENING / MANUAL: the delivery part inside {@link #unitCostMinor} (V97), for «закупка + доставка»; null = not split. */
    @Column(name = "unit_extra_minor")
    private Long unitExtraMinor;

    /** The cost is that of an earlier lot, taken over because these units were found on the shelf (V129). */
    @Column(name = "cost_guessed", nullable = false)
    private boolean costGuessed;

    /** Set by Hibernate on insert (the domain does not read the clock). */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Whose turn in the line these units have. */
    public Long place() {
        return fifoOriginId == null ? id : fifoOriginId;
    }

    public boolean batch() {
        return Kind.BATCH.name().equals(kind);
    }
}
