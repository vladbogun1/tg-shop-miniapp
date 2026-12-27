package com.maxsolch.shop.promo.app;

import com.maxsolch.shop.promo.domain.PromoCode;
import com.maxsolch.shop.promo.infra.PromoCodeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
     * The code issued to {@code owner} for this order, its row locked until the caller's transaction ends: a checkout
     * taking the code at the same moment gets either the size before the caller's change or the one after it.
     */
    public Optional<PromoCode> lockIssuedFor(long owner, String source, byte[] orderId) {
        return repository.codesIssuedFor(owner, source, orderId).stream().findFirst()
                .flatMap(repository::findByCodeForUpdate);
    }

    /**
     * The code with its row locked until the caller's transaction ends, so its {@code usesCount} cannot change after
     * it was checked. Not after {@link #find} in one transaction: the entity read first would keep the old count.
     */
    public Optional<PromoCode> lock(String code) {
        return repository.findByCodeForUpdate(code);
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
