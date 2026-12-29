package com.maxsolch.shop.procurement.domain;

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

/** One physical receipt of a supply: what was counted, the prices agreed to, and what went on the shelf. One is counted at a time. */
@Getter
@Entity
@Table(name = "supply_boxes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SupplyBox {

    /** VOID — given up before it was received; REVERSED — received and taken back; LEGACY — received on the old screen. */
    public enum State { COUNTING, POSTED, VOID, REVERSED, LEGACY }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "supply_id", nullable = false, updatable = false)
    private long supplyId;

    @Column(name = "box_no", nullable = false, updatable = false)
    private int boxNo;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "state", nullable = false, length = 16)
    private State state;

    @Column(name = "counted_by")
    private Long countedBy;

    @Column(name = "posted_by")
    private Long postedBy;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "reversed_at")
    private Instant reversedAt;

    @Column(name = "counts", nullable = false, columnDefinition = "JSON")
    private String counts;

    @Column(name = "discrepancies", nullable = false, columnDefinition = "JSON")
    private String discrepancies;

    @Column(name = "price_checks", columnDefinition = "JSON")
    private String priceChecks;

    @Column(name = "result", columnDefinition = "JSON")
    private String result;

    public static SupplyBox open(long supplyId, int no, long admin, Instant receivedAt, String counts, String discrepancies) {
        SupplyBox b = new SupplyBox();
        b.supplyId = supplyId;
        b.boxNo = no;
        b.state = State.COUNTING;
        b.countedBy = admin;
        b.receivedAt = receivedAt;
        b.counts = counts;
        b.discrepancies = discrepancies;
        return b;
    }

    public void counted(long admin, String counts) {
        requireCounting();
        this.countedBy = admin;
        this.counts = counts;
    }

    public void priced(String checks) {
        requireCounting();
        this.priceChecks = checks;
    }

    /** The result is written once: later decisions are kept in the discrepancies. */
    public void posted(long admin, Instant now, String result, String discrepancies) {
        requireCounting();
        this.state = State.POSTED;
        this.postedBy = admin;
        this.postedAt = now;
        this.result = result;
        this.discrepancies = discrepancies;
    }

    /** What people decided about the things that were put aside, and the prices agreed to later — also of a box of the old screen. */
    public void decided(String discrepancies) {
        if (state != State.LEGACY) {
            requirePosted();
        }
        this.discrepancies = discrepancies;
    }

    /** Everything it put on the shelf is off it again. */
    public void takenBack(Instant now) {
        requirePosted();
        this.state = State.REVERSED;
        this.reversedAt = now;
    }

    private void requirePosted() {
        if (state != State.POSTED) {
            throw new IllegalStateException("box " + id + " is " + state);
        }
    }

    public void givenUp() {
        requireCounting();
        this.state = State.VOID;
    }

    private void requireCounting() {
        if (state != State.COUNTING) {
            throw new IllegalStateException("box " + id + " is " + state);
        }
    }
}
