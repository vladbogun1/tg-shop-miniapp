package com.maxsolch.shop.procurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * One line of a batch (V73): a product or one of its variants, how many were ordered and arrived. For a supply of the
 * new section it is a fact, not a plan: units of one price that came in one box (V126); what is still expected is
 * in {@link SupplyLine}.
 */
@Getter
@Setter
@Entity
@Table(name = "preorder_batch_items")
public class PreorderBatchItem {

    /** What the units of a receipt are; LEGACY — received on the old screen, LEGACY_PLAN — its plan, nothing arrived. */
    public enum Receipt { NORMAL, DAMAGED, REPLACEMENT, SURPLUS, LEGACY, LEGACY_PLAN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "product_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] productId;

    @Column(name = "variant_id", columnDefinition = "BINARY(16)")
    private byte[] variantId;

    @Column(name = "qty_ordered", nullable = false)
    private int qtyOrdered;

    @Column(name = "qty_arrived")
    private Integer qtyArrived;

    /** Purchase price per unit in minor units of the batch currency; main admin only. */
    @Column(name = "unit_price_fx")
    private Long unitPriceFx;

    /** Weight of one unit, grams — for the BY_WEIGHT allocation (V74). */
    @Column(name = "weight_g")
    private Integer weightG;

    /** MANUAL allocation: this line's share of the batch expenses, UAH kopecks for the whole line. */
    @Column(name = "manual_extra_minor")
    private Long manualExtraMinor;

    @Column(name = "supply_line_id")
    private Long supplyLineId;

    @Column(name = "supply_box_id")
    private Long supplyBoxId;

    /** The number of the first unit of this group among the units of the supply line. */
    @Column(name = "unit_from")
    private Integer unitFrom;

    /** null — a line of the old screen that is still on the way. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "receipt_kind", length = 16)
    private Receipt receiptKind;

    /** When the box with these units came: the second box of a supply comes later than the supply itself. */
    @Column(name = "physical_at")
    private Instant physicalAt;

    /** The receipt these units were written down in before they turned out to be other goods. */
    @Column(name = "part_of_id")
    private Long partOfId;

    /** A plan carried over from the old screen: its goods arrive as receipts of their own. */
    public boolean plan() {
        return receiptKind == Receipt.LEGACY_PLAN;
    }

    /** Units added by hand may turn out to have come with this line; a receipt of the new section has its exact count. */
    public boolean takesHandUnits() {
        return receiptKind == null || receiptKind == Receipt.LEGACY;
    }

    public Instant cameAt(PreorderBatch batch) {
        return physicalAt != null ? physicalAt : batch.getArrivedAt();
    }
}
