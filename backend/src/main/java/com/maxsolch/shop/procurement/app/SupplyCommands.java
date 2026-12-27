package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.infra.SupplyEventStore;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Done;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The one way a supply is changed. A command is done once whatever the network repeats, only on the version its author saw, under
 * the lock of the supply; it raises the version by one and leaves one event. Nothing outside the database may be called from
 * {@code work}.
 */
@Component
public class SupplyCommands {

    /**
     * @param key     given by the client, the same for every repeat
     * @param version the version of the supply the author saw
     * @param body    what was asked, for telling a repeat from another command under the same key
     */
    public record Command(UUID key, Long version, String type, Object body) {
    }

    /** @param change what to remember; null — nothing had to be changed: no version and no event of a change */
    public record Outcome(SupplyChange change, String reason, List<String> warnings) {

        public static Outcome of(SupplyChange change) {
            return new Outcome(change, null, List.of());
        }

        /** Nothing had to be changed. */
        public static Outcome same(String... warnings) {
            return new Outcome(null, null, List.of(warnings));
        }

        public Outcome because(String why) {
            return new Outcome(change, why, warnings);
        }
    }

    private static final String SYSTEM = "system";
    private static final int DEADLOCK_TRIES = 4;

    private record Actor(String key, Long id) {
    }

    private final SupplyRepository supplies;
    private final SupplyEventStore events;
    private final SupplyJson json;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SupplyCommands(SupplyRepository supplies, SupplyEventStore events, SupplyJson json, CurrentActor actor, AdminDirectory admins,
                          PlatformTransactionManager transactions, Clock clock) {
        this.supplies = supplies;
        this.events = events;
        this.json = json;
        this.actor = actor;
        this.admins = admins;
        // every command holds the row of its supply; the gap locks of the default level only make new supplies wait for each other
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clock = clock;
    }

    /** A command of the current admin on a supply that is not deleted. */
    public SupplyMutation run(long supplyId, Command c, Function<Supply, Outcome> work) {
        return change(supplyId, c, work, false);
    }

    /** The same for a deleted one: only «Вернуть» works there. */
    public SupplyMutation onDeleted(long supplyId, Command c, Function<Supply, Outcome> work) {
        return change(supplyId, c, work, true);
    }

    /** A command that makes a supply; {@code work} saves it and says what to remember. */
    public SupplyMutation create(Command c, Supplier<Supply> work) {
        Actor who = admin();
        byte[] hash = hash(c, null);
        return once(who, c, hash, () -> {
            Supply s = work.get();
            return finish(s, who, c, hash, Outcome.of(SupplyChange.note(s.getTitle())));
        });
    }

    /**
     * The program itself: no version to compare, the key is made of what is done, so a repeated step changes nothing. Null — the
     * supply is gone.
     */
    public SupplyMutation system(long supplyId, String stableKey, String type, Function<Supply, Outcome> work) {
        Actor who = new Actor(SYSTEM, null);
        Command c = new Command(UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8)), null, type, stableKey);
        byte[] hash = hash(c, supplyId);
        return once(who, c, hash, () -> {
            Supply s = supplies.lockById(supplyId).filter(x -> !x.deleted()).orElse(null);
            if (s == null) {
                return null;
            }
            SupplyMutation done = repeated(who, c, hash);
            return done != null ? done : finish(s, who, c, hash, work.apply(s));
        });
    }

    /** The answer of this command when it was done before: asked first where the preparation is long. Null — it was not. */
    public SupplyMutation done(Command c, Long supplyId) {
        if (c.key() == null) {
            throw new DomainException.BadRequest(SupplyError.KEY_REQUIRED);
        }
        return repeated(admin(), c, hash(c, supplyId));
    }

    private SupplyMutation change(long supplyId, Command c, Function<Supply, Outcome> work, boolean deleted) {
        Actor who = admin();
        if (c.version() == null) {
            throw new DomainException.BadRequest(SupplyError.VERSION_REQUIRED);
        }
        byte[] hash = hash(c, supplyId);
        return once(who, c, hash, () -> {
            Supply s = supplies.lockById(supplyId).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            SupplyMutation done = repeated(who, c, hash);        // the same command may have been ahead in the queue for the lock
            if (done != null) {
                return done;
            }
            if (s.deleted() != deleted) {
                throw new DomainException.NotFound(SupplyError.NOT_FOUND);
            }
            if (s.getVersion() != c.version()) {
                throw conflict(s, c.version());
            }
            return finish(s, who, c, hash, work.apply(s));
        });
    }

    private SupplyMutation once(Actor who, Command c, byte[] hash, Supplier<SupplyMutation> work) {
        if (c.key() == null) {
            throw new DomainException.BadRequest(SupplyError.KEY_REQUIRED);
        }
        SupplyMutation done = repeated(who, c, hash);
        if (done != null) {
            return done;
        }
        try {
            return unlocked(work);
        } catch (DataIntegrityViolationException e) {
            SupplyMutation winner = repeated(who, c, hash);
            if (winner == null) {
                throw new DomainException.Conflict(SupplyError.BUSY);
            }
            return winner;
        }
    }

    /** The database may pick this transaction as the victim of a deadlock: it left nothing behind and is simply begun again. */
    private SupplyMutation unlocked(Supplier<SupplyMutation> work) {
        for (int left = DEADLOCK_TRIES; ; left--) {
            try {
                return tx.execute(t -> work.get());
            } catch (CannotAcquireLockException e) {
                if (left <= 1) {
                    throw e;
                }
            }
        }
    }

    private SupplyMutation finish(Supply s, Actor who, Command c, byte[] hash, Outcome o) {
        if (o.change() == null) {
            return answer(s, false, o.warnings());
        }
        s.changed(clock.instant());
        supplies.saveAndFlush(s);
        SupplyMutation m = answer(s, true, o.warnings());
        events.add(new SupplyEventStore.Entry(s.getId(), s.getVersion(), who.id(), who.key(), UuidUtil.toBytes(c.key()), hash, c.type(),
                o.reason(), json.write(o.change()), json.write(m), clock.instant()));
        return m;
    }

    private SupplyMutation answer(Supply s, boolean changed, List<String> warnings) {
        SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
        return new SupplyMutation(String.valueOf(s.getId()), s.getVersion(), changed, SupplyStep.of(s.getPhase(), d.blockers()), warnings);
    }

    private SupplyMutation repeated(Actor who, Command c, byte[] hash) {
        Done d = events.done(who.key(), UuidUtil.toBytes(c.key())).orElse(null);
        if (d == null) {
            return null;
        }
        if (!Arrays.equals(d.requestHash(), hash)) {
            throw new DomainException.Conflict(SupplyError.IDEMPOTENCY_REUSED);
        }
        return json.read(d.response(), SupplyMutation.class);
    }

    /** Who changed it meanwhile and which fields: the screen may repeat an independent change by itself. */
    private DomainException.Conflict conflict(Supply s, long seen) {
        List<SupplyEventStore.Row> later = events.since(s.getId(), seen);
        List<String> fields = later.stream().flatMap(r -> json.read(r.after(), SupplyChange.class).said().stream())
                .map(x -> x.scope() + "|" + x.field()).distinct().toList();
        String by = later.isEmpty() || later.getFirst().actorId() == null ? "" : admins.displayName(later.getFirst().actorId()).orElse("");
        return new DomainException.Conflict(SupplyError.VERSION_CONFLICT)
                .withDetails(Map.of("currentVersion", s.getVersion(), "changedBy", by, "changedFields", fields));
    }

    private Actor admin() {
        long id = actor.userId();
        return new Actor("admin:" + id, id);
    }

    private byte[] hash(Command c, Long supplyId) {
        return SupplyJson.sha256(c.type() + "|" + supplyId + "|" + c.version() + "|" + json.write(c.body()));
    }
}
