package com.maxsolch.shop.payment.infra;

import com.maxsolch.shop.payment.domain.PaymentInvoice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentInvoiceRepository extends JpaRepository<PaymentInvoice, byte[]> {

    /** Newest first. */
    List<PaymentInvoice> findByOrderIdOrderByCreatedAtDesc(byte[] orderId);

    /** Paid, and not given back in full: whoever issued them holds this money. Newest first. */
    @Query("select i from PaymentInvoice i where i.orderId in :orders and i.appliedAt is not null "
            + "and i.amountMinor > i.refundedMinor order by i.createdAt desc")
    List<PaymentInvoice> findKeptMoney(@Param("orders") Collection<byte[]> orders);

    Optional<PaymentInvoice> findByProviderAndExternalId(String provider, String externalId);

    /** Webhooks and status polls for one invoice run one after another. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from PaymentInvoice i where i.provider = :provider and i.externalId = :externalId")
    Optional<PaymentInvoice> findForUpdate(@Param("provider") String provider,
                                           @Param("externalId") String externalId);

    /** Invoices whose status may still change, created before {@code before}. */
    @Query("select i from PaymentInvoice i where i.status in :statuses and i.createdAt < :before")
    List<PaymentInvoice> findOpenCreatedBefore(@Param("statuses") Collection<String> statuses,
                                               @Param("before") Instant before);

    List<PaymentInvoice> findByRefundPendingUntilAfter(Instant now);

    boolean existsBySellerId(byte[] sellerId);

    /**
     * The seller's cashier has a payment page open (after a refused card it still takes another), a payment in progress
     * or a refund not confirmed yet.
     */
    @Query("select count(i) > 0 from PaymentInvoice i where i.sellerId = :seller "
            + "and (i.status in ('created', 'processing', 'hold') "
            + "or i.status = 'failure' and i.expiresAt > :now or i.refundPendingUntil > :now)")
    boolean existsUnfinished(@Param("seller") byte[] seller, @Param("now") Instant now);

    /** Pages that may still take money: open ones and, until they expire, the ones with a declined card. */
    @Query("select i from PaymentInvoice i where i.status in ('created', 'failure') and i.expiresAt > :expiresAfter")
    List<PaymentInvoice> findPayable(@Param("expiresAfter") Instant expiresAfter);

    /**
     * Paid invoices whose receipts may still be on their way: paid since {@code since}, or refunded
     * (a return check follows) and touched since then.
     */
    @Query("select i from PaymentInvoice i where i.appliedAt is not null and (i.appliedAt > :since "
            + "or (i.refundedMinor > 0 and i.updatedAt > :since))")
    List<PaymentInvoice> findReceiptCandidates(@Param("since") Instant since);
}
