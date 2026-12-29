package com.maxsolch.shop.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/** What a person decided about a card that is hidden. Showing or hiding the card by hand makes the decision void. */
@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ShelfPlan {

    public enum State {
        /** shown by itself as soon as units come that nobody waits for */
        LATER,
        /** stays hidden, the reason tells why */
        KEEP_HIDDEN,
        /** LATER has been carried out; what it was made for may still be taken back */
        SHOWN
    }

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "shelf_plan", length = 16)
    private State state;

    @Column(name = "shelf_reason", length = 500)
    private String reason;

    @Column(name = "shelf_admin_id")
    private Long adminId;

    @Column(name = "shelf_at")
    private Instant at;

    public ShelfPlan to(State next) {
        return new ShelfPlan(next, reason, adminId, at);
    }
}
