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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One order of a supplier inside a supply: its own number, currency and total. The one the pictures were uploaded to
 * also keeps the pictures and what was read on them; when they turn out to hold several orders, the others follow it.
 */
@Getter
@Entity
@Table(name = "supply_documents")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SupplyDocument {

    /** LEGACY — carried over from the old screen; EXCLUDED — not an order after all. */
    public enum State { READING, REVIEW, FIXED, LEGACY, EXCLUDED }

    private static final String EMPTY = "{\"schemaVersion\":1}";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "supply_id", nullable = false)
    private long supplyId;

    @Column(name = "legacy_draft_id", updatable = false)
    private Long legacyDraftId;

    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "market", length = 32)
    private String market;

    @Column(name = "order_no", length = 160)
    private String orderNo;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "order_key", length = 32)
    private byte[] orderKey;

    @Column(name = "order_live", nullable = false)
    private boolean orderLive;

    @Column(name = "ordered_on")
    private LocalDate orderedOn;

    @Column(name = "currency", length = 3)
    private String currency;

    @Column(name = "fx_rate", precision = 12, scale = 4)
    private BigDecimal fxRate;

    @Column(name = "rate_on")
    private LocalDate rateOn;

    @Column(name = "rate_source", length = 16)
    private String rateSource;

    @Column(name = "goods_minor")
    private Long goodsMinor;

    @Column(name = "payable_minor")
    private Long payableMinor;

    @Column(name = "freight_minor")
    private Long freightMinor;

    @Column(name = "reading_rev", nullable = false)
    private long readingRev;

    @Column(name = "reading_active", nullable = false)
    private boolean readingActive;

    @Column(name = "file_manifest", nullable = false, columnDefinition = "JSON")
    private String fileManifest;

    @Column(name = "readings", nullable = false, columnDefinition = "JSON")
    private String readings;

    @Column(name = "evidence", nullable = false, columnDefinition = "JSON")
    private String evidence;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "state", nullable = false, length = 16)
    private State state;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** @param owner whose pictures they are: the reading runs in their name */
    public static SupplyDocument of(long supplyId, long owner, State state, String fileManifest, Instant now) {
        SupplyDocument d = new SupplyDocument();
        d.supplyId = supplyId;
        d.ownerId = owner;
        d.state = state;
        d.orderLive = true;
        d.fileManifest = fileManifest == null ? EMPTY : fileManifest;
        d.readings = EMPTY;
        d.evidence = EMPTY;
        d.createdAt = now;
        d.updatedAt = now;
        return d;
    }

    /** The number of a new reading: answers to the earlier ones are not taken any more. */
    public long nextReading() {
        return ++readingRev;
    }

    /** The next order found on the same pictures: it has no pictures of its own. */
    public static SupplyDocument follower(SupplyDocument of, Instant now) {
        return of(of.supplyId, of.ownerId == null ? 0 : of.ownerId, State.REVIEW, null, now);
    }

    public boolean live() {
        return state != State.EXCLUDED;
    }

    /** What the review made of it. */
    public void reviewed(OrderHead h, String evidence, State state, Instant now) {
        this.supplierId = h.supplierId();
        this.orderNo = h.orderNo();
        this.orderKey = h.orderKey();
        this.orderLive = h.orderLive();
        this.orderedOn = h.orderedOn();
        this.currency = h.currency();
        this.fxRate = h.rate();
        this.rateOn = h.rateOn();
        this.rateSource = h.rateSource();
        this.goodsMinor = h.goodsMinor();
        this.payableMinor = h.payableMinor();
        this.freightMinor = h.freightMinor();
        this.evidence = evidence;
        this.state = state;
        this.updatedAt = now;
    }

    /**
     * The head of one order.
     *
     * @param orderLive false — another live supply has this number already: the unique key belongs to it
     */
    public record OrderHead(Long supplierId, String orderNo, byte[] orderKey, boolean orderLive, LocalDate orderedOn, String currency,
                            BigDecimal rate, LocalDate rateOn, String rateSource, Long goodsMinor, Long payableMinor, Long freightMinor) {

        public static final OrderHead NONE = new OrderHead(null, null, null, true, null, null, null, null, null, null, null, null);
    }

    /** A person typed another rate for an order that is fixed already. */
    public void rated(BigDecimal rate, Instant now) {
        fxRate = rate;
        rateOn = null;
        rateSource = "MANUAL";
        updatedAt = now;
    }

    /** Its order goes with another supply from now on. */
    public void movesTo(long supply, Instant now) {
        supplyId = supply;
        updatedAt = now;
    }

    /** The order as it was checked; pictures that turned out to be no order stay out. */
    public void fixed(Instant now) {
        if (live()) {
            state = State.FIXED;
            updatedAt = now;
        }
    }

    /** The purchase it stood for was entered by mistake. */
    public void excluded(Instant now) {
        state = State.EXCLUDED;
        updatedAt = now;
    }

    /** The supply is deleted, cancelled or merged — or back: its order numbers are free or taken again. */
    public void orderLive(boolean live) {
        this.orderLive = live;
    }

    /** @param active the timer goes on with it */
    public void read(String json, boolean active, Instant now) {
        readings = json;
        readingActive = active;
        updatedAt = now;
    }
}
