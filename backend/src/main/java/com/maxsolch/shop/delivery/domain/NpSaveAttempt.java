package com.maxsolch.shop.delivery.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

/** A waybill being made at Nova Poshta (V116): written before the request, gone once the waybill is saved here. */
@Getter
@Entity
@Table(name = "np_save_attempts")
public class NpSaveAttempt {

    @Id
    @Column(name = "order_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] orderId;

    @Column(name = "account_id", columnDefinition = "BINARY(16)", nullable = false)
    private byte[] accountId;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;

    protected NpSaveAttempt() {
    }

    public NpSaveAttempt(byte[] orderId, byte[] accountId, Instant sentAt) {
        this.orderId = orderId;
        this.accountId = accountId;
        this.sentAt = sentAt;
    }
}
