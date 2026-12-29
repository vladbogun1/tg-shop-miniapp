package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.NpSaveAttempt;
import com.maxsolch.shop.delivery.infra.NpAccountRepository;
import com.maxsolch.shop.delivery.infra.NpSaveAttemptRepository;
import com.maxsolch.shop.order.app.ShipmentOrders;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Waybills being made at NP. The row is committed before the request goes out and removed in the transaction that
 * saves the waybill ({@link ShipmentStore}), so whatever happens in between — no answer, a crash, our database — the
 * next «Створити ТТН» looks for the waybill in the cabinet it was sent to. While a row is there, that cabinet keeps
 * its key: the cabinet's row is locked both here and where the key is erased.
 */
@Component
class SaveAttempts {

    /** NP itself forgets a waybill nobody handed over; an older attempt says nothing any more. */
    static final Duration KEEP = Duration.ofDays(60);
    /** NP may still be working on a request it did not answer: «not there» means nothing before this passes. */
    static final Duration SETTLE = Duration.ofMinutes(2);

    private final NpSaveAttemptRepository repository;
    private final NpAccountRepository accounts;
    private final NpAccountKeys keys;
    private final ShipmentOrders orders;
    private final Sellers sellers;
    private final TransactionTemplate tx;
    private final Clock clock;

    SaveAttempts(NpSaveAttemptRepository repository, NpAccountRepository accounts, NpAccountKeys keys,
                 ShipmentOrders orders, Sellers sellers, TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.accounts = accounts;
        this.keys = keys;
        this.orders = orders;
        this.sellers = sellers;
        this.tx = tx;
        this.clock = clock;
    }

    /** Before the request; not written = nothing is sent. From here on the order stays with its seller. */
    void begin(byte[] orderId, byte[] accountId) {
        tx.executeWithoutResult(t -> {
            if (!sellers.of(orders.holdSeller(orderId)).id().equals(UuidUtil.toString(accountId))) {
                throw NpErrors.bad("Заказ только что передали другому ФОПу — обновите страницу и повторите");
            }
            NpAccount a = accounts.findLocked(accountId).orElseThrow(() -> NpErrors.bad("Кабинет Новой почты удалили"));
            if (keys.open(a) == null) {
                throw NpErrors.bad("Ключ кабинета «" + a.getName() + "» только что стёрли");
            }
            repository.save(new NpSaveAttempt(orderId, accountId, clock.instant()));
        });
    }

    /** The waybill is saved here, or NP said no. Joins the caller's transaction. */
    void clear(byte[] orderId) {
        tx.executeWithoutResult(t -> repository.forget(orderId));
    }

    Optional<NpSaveAttempt> of(byte[] orderId) {
        return repository.findById(orderId).filter(a -> a.getSentAt().isAfter(oldest()));
    }

    boolean settled(NpSaveAttempt a) {
        return a.getSentAt().isBefore(clock.instant().minus(SETTLE));
    }

    /** Orders whose waybill may be in this cabinet without us knowing. */
    List<byte[]> ordersIn(byte[] accountId) {
        return repository.findByAccountIdAndSentAtAfter(accountId, oldest()).stream().map(NpSaveAttempt::getOrderId).toList();
    }

    /** They hold a cabinet that is being deleted (foreign key). */
    void forgetExpired() {
        tx.executeWithoutResult(t -> repository.forgetOlder(oldest()));
    }

    private Instant oldest() {
        return clock.instant().minus(KEEP);
    }
}
