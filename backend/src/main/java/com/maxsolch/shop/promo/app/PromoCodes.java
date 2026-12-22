package com.maxsolch.shop.promo.app;

import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.promo.infra.PromoCodeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Promo codes as other modules need them: a code they issue themselves (review bonus, gift-case prize), their
 * own list for a customer, a lookup by code. Applying a code to an order is {@link PromoService}'s job.
 */
@Service
public class PromoCodes {

    private final PromoCodeRepository repository;

    public PromoCodes(PromoCodeRepository repository) {
        this.repository = repository;
    }

    /** Saves a code inside the caller's transaction. */
    public PromoCode save(PromoCode code) {
        return repository.save(code);
    }

    /** Switches a code off, inside the caller's transaction (the module of the code owns the change). */
    public void deactivate(PromoCode code) {
        code.deactivate();
        repository.save(code);
    }

    /**
     * Makes the unused code issued to {@code owner} for this order bigger, inside the caller's transaction. The row is
     * locked, so a checkout taking the code at the same moment gets either the old size or the new one.
     *
     * @return the code when it grew; empty when there is none, it is used or expired, or it is not smaller
     */
    public Optional<PromoCode> grow(long owner, String source, byte[] orderId, int percent, long maxDiscountMinor,
                                    Instant now) {
        return repository.codesIssuedFor(owner, source, orderId).stream().findFirst()
                .flatMap(repository::findByCodeForUpdate)
                .filter(code -> code.growTo(percent, maxDiscountMinor, now))
                .map(repository::save);
    }

    @Transactional(readOnly = true)
    public Optional<PromoCode> find(String code) {
        return repository.findByCode(code);
    }

    /** A customer's personal codes, newest first. */
    @Transactional(readOnly = true)
    public List<PromoCode> ownedBy(long userId) {
        return repository.findByOwnerUserIdOrderByCreatedAtDesc(userId);
    }
}
