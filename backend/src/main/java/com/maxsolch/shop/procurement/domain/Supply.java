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
import java.time.LocalDate;

/**
 * A supply from the first screenshot to the last box (V126). The number is given at once and stays the same everywhere;
 * the batch of the accounting appears under it when the order is fixed. Every command raises {@code version} by one
 * under a row lock and leaves one event, so {@code version} is counted here and not by JPA.
 */
@Getter
@Entity
@Table(name = "supplies")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Supply {

    public enum Phase {
        READING, REVIEW, FIXED, PARTIAL, RECEIVED, CANCELLED, MERGED;

        /** The purchase is not fixed yet: everything may be changed and the supply may be deleted. */
        public boolean draft() {
            return this == READING || this == REVIEW;
        }

        /** Something is still expected. */
        public boolean expected() {
            return this == FIXED || this == PARTIAL;
        }
    }

    /** The way of what has not arrived yet. */
    public enum Transport { ORDERED, IN_TRANSIT, CUSTOMS }

    /** What is known about the cost of the delivery. */
    public enum Freight { UNKNOWN, INCLUDED, FREE, WAITING, INVOICED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "batch_id")
    private Long batchId;

    @Column(name = "legacy_draft_id", updatable = false)
    private Long legacyDraftId;

    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "title", nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "phase", nullable = false, length = 20)
    private Phase phase;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "transport", nullable = false, length = 16)
    private Transport transport;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "read_rev", nullable = false)
    private long readRev;

    @Column(name = "review_rev", nullable = false)
    private int reviewRev;

    @Column(name = "cost_rev", nullable = false)
    private long costRev;

    @Column(name = "on_hand", nullable = false)
    private boolean onHand;

    @Column(name = "preorder_enabled", nullable = false)
    private boolean preorderEnabled;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "freight_state", nullable = false, length = 16)
    private Freight freightState;

    @Column(name = "freight_due")
    private LocalDate freightDue;

    @Column(name = "freight_closed", nullable = false)
    private boolean freightClosed;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "input_hash", length = 32, updatable = false)
    private byte[] inputHash;

    @Column(name = "details", nullable = false, columnDefinition = "JSON")
    private String details;

    @Column(name = "merged_into")
    private Long mergedInto;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** @param inputHash of the uploaded files; null — typed by hand */
    public static Supply open(long ownerId, String title, byte[] inputHash, Phase phase, String details, Instant now) {
        Supply s = new Supply();
        s.ownerId = ownerId;
        s.title = title;
        s.inputHash = inputHash;
        s.phase = phase;
        s.transport = Transport.ORDERED;
        s.freightState = Freight.UNKNOWN;
        s.reviewRev = 1;
        s.details = details;
        s.createdAt = now;
        s.updatedAt = now;
        return s;
    }

    /** What people said and what the readings gave, shown in the lists and on the head of the supply. */
    public void describe(String title, Long supplierId, boolean onHand, Freight freight, LocalDate freightDue, String details) {
        this.title = title;
        this.supplierId = supplierId;
        this.onHand = onHand;
        this.freightState = freight;
        this.freightDue = freightDue;
        this.details = details;
    }

    /** Between the reading and the check a draft goes both ways: the pictures may be read again. */
    public void draftIs(Phase next) {
        if (!phase.draft() || !next.draft()) {
            throw new IllegalStateException("supply " + id + ": " + phase + " -> " + next);
        }
        phase = next;
    }

    /** The order is fixed: {@code batch} — its batch in the accounting, normally of the same number. */
    public void fixed(long batch) {
        if (phase != Phase.REVIEW) {
            throw new IllegalStateException("supply " + id + ": " + phase + " -> FIXED");
        }
        phase = Phase.FIXED;
        batchId = batch;
    }

    /** Back to the check; the batch stays under the supply and is used again. */
    public void reopened() {
        if (phase != Phase.FIXED) {
            throw new IllegalStateException("supply " + id + ": " + phase + " -> REVIEW");
        }
        phase = Phase.REVIEW;
        reviewRev++;
    }

    /**
     * Goods went into the accounting or out of it again; {@code rest} — something is still expected. A box taken back leaves the supply
     * PARTIAL even when it was the only one: its batch has arrived.
     */
    public void received(boolean rest) {
        if (phase != Phase.RECEIVED) {
            requireExpecting();
        }
        phase = rest ? Phase.PARTIAL : Phase.RECEIVED;
    }

    /** The calculation of the cost is another one now. */
    public void costsChanged() {
        costRev++;
    }

    /** All the expenses are in: the cost of its goods is final. */
    public void costsClosed(boolean closed) {
        freightClosed = closed;
    }

    /** The rest of the goods moves along its way. */
    public void goes(Transport next) {
        requireExpecting();
        transport = next;
    }

    /** Whether new people may order what has not come. */
    public void preorder(boolean open) {
        requireExpecting();
        preorderEnabled = open;
    }

    /** What only the program keeps about the supply changed; the words people said are the same. */
    public void remembers(String details) {
        this.details = details;
    }

    /** Nothing of it will come. The lines stay as they were ordered. */
    public void cancelled() {
        requireExpecting();
        phase = Phase.CANCELLED;
    }

    /** It will come after all; a batch cancelled before its first unit is open again. */
    public void expectedAgain() {
        if (phase != Phase.CANCELLED) {
            throw new IllegalStateException("supply " + id + ": " + phase + " -> FIXED");
        }
        phase = Phase.FIXED;
    }

    /** A new supply for a part of the goods of {@code from}: what customers were promised about them is the same. */
    public void partOf(Supply from) {
        supplierId = from.supplierId;
        transport = from.transport;
        preorderEnabled = from.preorderEnabled;
    }

    /** Its goods go under another supply; the number stays to be found by. */
    public void merged(long into) {
        if (!phase.draft() && phase != Phase.FIXED) {
            throw new IllegalStateException("supply " + id + ": " + phase + " -> MERGED");
        }
        phase = Phase.MERGED;
        mergedInto = into;
    }

    public void unmerged(boolean draft) {
        if (phase != Phase.MERGED) {
            throw new IllegalStateException("supply " + id + " in " + phase + " is not merged");
        }
        phase = draft ? Phase.REVIEW : Phase.FIXED;
        mergedInto = null;
    }

    public void requireExpecting() {
        if (phase != Phase.FIXED && phase != Phase.PARTIAL) {
            throw new IllegalStateException("supply " + id + " in " + phase + " expects nothing");
        }
    }

    public boolean deleted() {
        return deletedAt != null;
    }

    public void delete(Instant now) {
        deletedAt = now;
    }

    public void restore() {
        deletedAt = null;
    }

    /** A command is done: the next version, which its event carries. */
    public long changed(Instant now) {
        updatedAt = now;
        return ++version;
    }

    /** The screen that watches the reading has something new to show; the version of the supply is not touched. */
    public void readingMoved() {
        readRev++;
    }
}
