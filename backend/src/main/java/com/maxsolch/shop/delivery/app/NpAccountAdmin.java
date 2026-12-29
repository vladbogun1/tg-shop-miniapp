package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.KeyCheck;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderConfig;
import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.NpConnections;
import com.maxsolch.shop.delivery.infra.NpAccountRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.SellerAdmin;
import com.maxsolch.shop.seller.app.Sellers;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * «Кабинеты Новой почты» in the settings: add, pick the one that makes new waybills, change or erase a key, close,
 * delete — each to the admin audit. A key is tried at NP before it is kept and never goes back to the browser.
 */
@Service
public class NpAccountAdmin {

    private static final int NAME_MAX = 60;

    private final NpAccountRepository repository;
    private final NpAccounts accounts;
    private final Sellers sellers;
    private final SellerAdmin plans;
    private final NpAccountKeys keys;
    private final NpAccountUse use;
    private final NovaPoshtaSenderService senders;
    private final NpConnections connections;
    private final AdminAuditService audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    NpAccountAdmin(NpAccountRepository repository, NpAccounts accounts, Sellers sellers, SellerAdmin plans, NpAccountKeys keys, NpAccountUse use,
                   NovaPoshtaSenderService senders, NpConnections connections, AdminAuditService audit,
                   TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.accounts = accounts;
        this.sellers = sellers;
        this.plans = plans;
        this.keys = keys;
        this.use = use;
        this.senders = senders;
        this.connections = connections;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    public enum KeyState { SET, MISSING, BROKEN }

    /**
     * @param keyState  BROKEN = entered, but does not open on this server
     * @param serverKey the key is the server's {@code NOVAPOSHTA_API_KEY}
     * @param inWork    parcels that still need this cabinet's key
     * @param moving    of those, not picked up yet; the rest may only come back as a return
     * @param deletable it never made a waybill and has no orders
     * @param notReady  why it cannot make new waybills; null = it can
     */
    public record AccountView(String id, String name, KeyState keyState, @Nullable String keyTail, boolean serverKey,
                              boolean creating, boolean closed, @Nullable SenderConfig sender, long inWork, long moving,
                              boolean deletable, @Nullable String notReady) {
    }

    public record AccountsResponse(List<AccountView> accounts, boolean dryRun) {
    }

    public AccountsResponse list() {
        return new AccountsResponse(repository.findAllByOrderByCreatedAtAsc().stream().map(this::view).toList(),
                connections.dryRun());
    }

    /** The sender new waybills go out from (the branch picker of «К отправке»); null until set up. */
    public SenderResponse creatingSender() {
        NpAccounts.Cabinet c = accounts.creating();
        return new SenderResponse(c.sender(), c.api().keyConfigured(), connections.dryRun());
    }

    public record SenderResponse(@Nullable SenderConfig sender, boolean keyConfigured, boolean dryRun) {
    }

    /** The key is checked by loading the sender with it: a wrong one is not saved. New waybills do not move here yet. */
    public AccountsResponse add(String name, String rawKey) {
        String key = NpAccountKeys.entered(rawKey);
        NpAccount a = new NpAccount();
        a.setId(UuidUtil.randomBytes());
        a.setName(name(name, null));
        a.setCreatedAt(clock.instant());
        SenderConfig sender = senders.loadFromCabinet(connections.api(key), null);
        requireNewCounterparty(sender);
        keys.seal(a, key);
        accounts.setSender(a, sender);
        tx.executeWithoutResult(t -> {
            repository.saveAndFlush(a);
            sellers.register(a.getId(), a.getName());
        });
        record("NP_ACCOUNT_ADD", a, "добавлен кабинет " + title(a) + ": " + sender.counterpartyName());
        return list();
    }

    public AccountsResponse rename(String id, String name) {
        NpAccount a = account(id);
        String was = a.getName();
        String now = name(name, a);
        change(a, x -> {
            x.setName(now);
            sellers.rename(x.getId(), now);
        });
        record("NP_ACCOUNT_RENAME", a, "кабинет «" + was + "» теперь «" + now + "»");
        return list();
    }

    /** Only another key of the same cabinet: the waybills already made belong to its counterparty. */
    public AccountsResponse changeKey(String id, String rawKey) {
        String key = NpAccountKeys.entered(rawKey);
        NpAccount a = account(id);
        SenderConfig old = accounts.sender(a);
        SenderConfig loaded = senders.loadFromCabinet(connections.api(key), old);
        if (old == null) {
            requireNewCounterparty(loaded);
        } else {
            requireSameOwner(loaded, old);
        }
        change(a, x -> {
            keys.seal(x, key);
            accounts.setSender(x, loaded);
        });
        record("NP_ACCOUNT_KEY", a, "новый ключ кабинета " + title(a));
        return list();
    }

    /** New orders, the checkout price and the street search go through this cabinet from now on; placed orders stay. */
    public AccountsResponse select(String id) {
        NpAccount a = account(id);
        if (accounts.isCreating(a)) {
            return list();
        }
        String notReady = accounts.notReady(a);
        if (notReady != null) {
            throw NpErrors.bad("Кабинет " + title(a) + " не готов создавать ТТН: " + notReady);
        }
        KeyCheck check = senders.checkKey(accounts.cabinet(a).api());
        if (!check.ok()) {
            throw NpErrors.bad("Новая почта не приняла ключ кабинета " + title(a) + ": " + check.message());
        }
        String was = accounts.creating().name();
        tx.executeWithoutResult(t -> {
            repository.clearCreating();
            NpAccount now = locked(a);
            if (accounts.notReady(now) != null) {
                throw NpErrors.bad("Кабинет " + title(a) + " только что изменили: " + accounts.notReady(now));
            }
            repository.setCreating(a.getId());
            use.keepOrders();
            sellers.makeMain(a.getId(), a.getName());
            String why = plans.notReadyAsMain(a.getId());
            if (why != null) {
                throw NpErrors.bad(title(a) + " не готов к новым заказам: " + why);
            }
        });
        record("NP_ACCOUNT_SELECT", a, "новые заказы отправляет " + title(a) + " (раньше — «" + was + "»)");
        return list();
    }

    /** Makes no new waybills; the old ones are followed, printed and cancelled as before. */
    public AccountsResponse close(String id) {
        NpAccount a = account(id);
        change(a, x -> {
            requireNotCreating(x, "закрыть");
            use.requireNoOrders(x);
            x.setClosed(true);
        });
        record("NP_ACCOUNT_CLOSE", a, "кабинет " + title(a) + " закрыт");
        return list();
    }

    public AccountsResponse reopen(String id) {
        NpAccount a = account(id);
        change(a, x -> x.setClosed(false));
        record("NP_ACCOUNT_REOPEN", a, "кабинет " + title(a) + " снова открыт");
        return list();
    }

    public AccountsResponse eraseKey(String id) {
        NpAccount a = account(id);
        requireNotCreating(a, "стереть ключ");
        change(a, x -> {
            // Under the row's lock: a waybill about to be made in this cabinet waits for it, or is already noted.
            use.requireIdle(x);
            requireNotCreating(x, "стереть ключ");
            use.requireNoOrders(x);
            NpAccountKeys.erase(x);
        });
        record("NP_ACCOUNT_KEY_ERASE", a, "ключ кабинета " + title(a) + " стёрт");
        return list();
    }

    public AccountsResponse delete(String id) {
        NpAccount a = account(id);
        requireNotCreating(a, "удалить");
        tx.executeWithoutResult(t -> {
            NpAccount now = locked(a);
            use.requireIdle(now);
            if (use.madeAny(now)) {
                throw NpErrors.bad("В кабинете " + title(a) + " есть ТТН — удалить его нельзя, можно закрыть и стереть ключ");
            }
            if (use.soldAny(now)) {
                throw NpErrors.bad("На " + title(a) + " оформлены заказы — удалить его нельзя, можно закрыть и стереть ключ");
            }
            use.forgetExpired();
            requireNotCreating(now, "удалить");
            sellers.remove(now.getId());
            repository.delete(now);
        });
        record("NP_ACCOUNT_DELETE", a, "кабинет " + title(a) + " удалён");
        return list();
    }

    public KeyCheck checkKey(String id) {
        return senders.checkKey(accounts.cabinet(account(id)).api());
    }

    public AccountsResponse loadSender(String id) {
        NpAccount a = account(id);
        NpAccounts.Cabinet c = accounts.cabinet(a);
        if (!c.api().keyConfigured()) {
            throw NpErrors.keyMissing();
        }
        SenderConfig sender = senders.loadFromCabinet(c.api(), c.sender());
        if (c.sender() != null) {
            requireSameOwner(sender, c.sender());
        }
        change(a, x -> accounts.setSender(x, sender));
        record("NP_SENDER_LOAD", a, title(a) + ": отправитель загружен из кабинета НП: " + sender.counterpartyName());
        return list();
    }

    public AccountsResponse saveSender(String id, SenderConfig body) {
        if (body == null) {
            throw NpErrors.bad("Пустой запрос");
        }
        NpAccount a = account(id);
        SenderConfig sender = senders.edited(accounts.sender(a), body);
        change(a, x -> accounts.setSender(x, sender));
        record("NP_SENDER", a, title(a) + ": отделения отправки: " + sender.warehouses().stream()
                .map(w -> "№" + w.number()).reduce((x, y) -> x + ", " + y).orElse("—"));
        return list();
    }

    private AccountView view(NpAccount a) {
        boolean opens = keys.open(a) != null;
        KeyState state = opens ? KeyState.SET
                : NpAccount.KEY_SEALED.equals(a.getKeySource()) ? KeyState.BROKEN : KeyState.MISSING;
        return new AccountView(UuidUtil.toString(a.getId()), a.getName(), state, keys.tail(a),
                NpAccount.KEY_ENV.equals(a.getKeySource()), accounts.isCreating(a), a.isClosed(),
                accounts.sender(a), use.inWork(a), use.moving(a),
                !accounts.isCreating(a) && use.unused(a), accounts.notReady(a));
    }

    /** The waybills already made belong to {@code old}; the server's own key may have been replaced in its settings too. */
    private static void requireSameOwner(SenderConfig loaded, SenderConfig old) {
        if (!loaded.counterpartyRef().equals(old.counterpartyRef())) {
            throw NpErrors.bad("Это ключ другого кабинета («" + loaded.counterpartyName() + "») — добавьте его как "
                    + "новый, иначе старые ТТН нельзя будет изменить и напечатать");
        }
    }

    private void requireNewCounterparty(SenderConfig sender) {
        for (NpAccount other : repository.findAll()) {
            SenderConfig s = accounts.sender(other);
            if (s != null && sender.counterpartyRef().equals(s.counterpartyRef())) {
                throw NpErrors.bad("Это ключ кабинета " + title(other) + ", он уже добавлен");
            }
        }
    }

    private void requireNotCreating(NpAccount a, String what) {
        if (accounts.isCreating(a)) {
            throw NpErrors.bad("Кабинет " + title(a) + " создаёт новые ТТН — чтобы " + what
                    + ", сначала выберите другой");
        }
    }

    /** Re-read and saved in one short transaction: NP was asked before it. */
    private void change(NpAccount a, Consumer<NpAccount> edit) {
        tx.executeWithoutResult(t -> edit.accept(locked(a)));
    }

    private NpAccount locked(NpAccount a) {
        return repository.findLocked(a.getId()).orElseThrow(() -> NpErrors.bad("Такого кабинета Новой почты нет"));
    }

    private NpAccount account(String id) {
        return repository.findById(UuidUtil.toBytes(id)).orElseThrow(() -> NpErrors.bad("Такого кабинета Новой почты нет"));
    }

    private String name(String raw, NpAccount self) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > NAME_MAX) {
            throw NpErrors.bad("Название кабинета — от 1 до " + NAME_MAX + " знаков");
        }
        boolean taken = repository.findAll().stream().anyMatch(x -> x.getName().equalsIgnoreCase(name)
                && (self == null || !Arrays.equals(x.getId(), self.getId())));
        if (taken) {
            throw NpErrors.bad("Кабинет с таким названием уже есть");
        }
        return name;
    }

    private static String title(NpAccount a) {
        return "«" + a.getName() + "»";
    }

    private void record(String action, NpAccount a, String text) {
        audit.record(action, "SETTINGS", UuidUtil.toString(a.getId()), text);
    }
}
