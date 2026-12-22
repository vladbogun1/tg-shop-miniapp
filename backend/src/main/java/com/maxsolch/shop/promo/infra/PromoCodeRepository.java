package com.maxsolch.shop.promo.infra;

import com.maxsolch.shop.promo.domain.PromoCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PromoCodeRepository extends JpaRepository<PromoCode, byte[]>, JpaSpecificationExecutor<PromoCode> {

    Optional<PromoCode> findByCodeAndActiveTrue(String code);

    /**
     * Locks the promo row so the {@code usesCount < maxUses} check and the increment cannot
     * interleave with another checkout — otherwise a "last use" code is consumable N times at once.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PromoCode p where p.code = :code and p.active = true")
    Optional<PromoCode> findByCodeAndActiveTrueForUpdate(@Param("code") String code);

    Optional<PromoCode> findByCode(String code);

    /** Same row lock as above, regardless of {@code active} — for giving a use back. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PromoCode p where p.code = :code")
    Optional<PromoCode> findByCodeForUpdate(@Param("code") String code);

    /**
     * Locked load for the admin editor: saving the form writes the whole row, and without the lock a
     * checkout that took a use in between had its {@code uses_count++} overwritten by the stale form.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PromoCode p where p.id = :id")
    Optional<PromoCode> findByIdForUpdate(@Param("id") byte[] id);

    /**
     * The code issued to this customer for this order. Only the text: the row itself is then loaded under a lock
     * ({@link #findByCodeForUpdate}), and an entity read before the lock would keep its stale {@code usesCount}.
     */
    @Query("select p.code from PromoCode p where p.ownerUserId = :owner and p.source = :source "
            + "and p.sourceOrderId = :orderId order by p.createdAt desc")
    List<String> codesIssuedFor(@Param("owner") Long owner, @Param("source") String source,
                                @Param("orderId") byte[] orderId);

    List<PromoCode> findAllByOrderByCreatedAtDesc();

    /** Personal codes of one customer (review bonuses, V44), newest first. */
    List<PromoCode> findByOwnerUserIdOrderByCreatedAtDesc(Long ownerUserId);
}
