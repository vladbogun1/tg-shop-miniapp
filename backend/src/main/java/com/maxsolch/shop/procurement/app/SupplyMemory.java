package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.tx.OnCommitted;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyEvents.MemoryRevoked;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.MemoryRule;
import com.maxsolch.shop.procurement.domain.evidence.MemoryRule.Chosen;
import com.maxsolch.shop.procurement.domain.evidence.MemoryRule.Observed;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Remembered;
import com.maxsolch.shop.procurement.infra.SupplyEventStore;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Marks;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyMemoryStore;
import com.maxsolch.shop.procurement.infra.SupplyMemoryStore.Linked;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/**
 * What the words of a supplier have meant so far. Nobody can declare a link proven: it follows from what came and was checked
 * ({@link MemoryRule}); a person can only take it back, and then the drafts that relied on it are reviewed again.
 */
@Slf4j
@Service
public class SupplyMemory {

    private static final String ACTOR = "system";

    /** @param supplies every live supply with the same words: what was chosen there is worth another look */
    public record MemoryRevocation(SupplyMutation supply, List<LinkedSupply> supplies) {
    }

    public record LinkedSupply(String id, String title, Supply.Phase phase) {
    }

    private final SupplyMemoryStore store;
    private final SupplyEventStore events;
    private final SupplyLineRepository lines;
    private final SupplyCommands commands;
    private final SupplyReview review;
    private final SupplyAccess access;
    private final SupplyJson json;
    private final DomainEvents after;
    private final Clock clock;
    private final ExecutorService worker;

    SupplyMemory(SupplyMemoryStore store, SupplyEventStore events, SupplyLineRepository lines, SupplyCommands commands, SupplyReview review,
                 SupplyAccess access, SupplyJson json, DomainEvents after, Clock clock, Workers workers) {
        this.store = store;
        this.events = events;
        this.lines = lines;
        this.commands = commands;
        this.review = review;
        this.access = access;
        this.json = json;
        this.after = after;
        this.clock = clock;
        this.worker = workers.single("supply-memory");
    }

    /** By {@link MemoryRule#hex}. */
    static Map<String, Remembered> known(SupplyMemoryStore store, SupplyJson json) {
        Map<String, List<Observed>> seen = new LinkedHashMap<>();
        store.observed().forEach(m -> seen.computeIfAbsent(MemoryRule.hex(m.key()), k -> new ArrayList<>()).add(json.read(m.data(), Observed.class)));
        if (seen.isEmpty()) {
            return Map.of();
        }
        Map<String, List<Chosen>> chosen = new HashMap<>();
        store.chosen().forEach(c -> chosen.computeIfAbsent(MemoryRule.hex(c.key()), k -> new ArrayList<>()).add(c.card()));
        Map<String, Remembered> out = new HashMap<>();
        seen.forEach((k, all) -> out.put(k, MemoryRule.of(all, chosen.getOrDefault(k, List.of()))));
        return out;
    }

    /**
     * The goods of a line came. Goes with the transaction of the receiving; a repeat of it adds nothing.
     *
     * @param orderKey the identity of the order; null — unknown, such a receipt cannot be told from another one and proves nothing
     * @param marked   the execution was checked by the goods themselves
     */
    @Transactional
    public void observed(SupplyLine line, byte[] orderKey, long boxId, boolean marked) {
        if (line.getMemoryKey() == null || orderKey == null || line.product() == null) {
            return;
        }
        String once = "memory:" + line.getId() + ":" + boxId;
        byte[] key = UuidUtil.toBytes(UUID.nameUUIDFromBytes(once.getBytes(StandardCharsets.UTF_8)));
        if (events.done(ACTOR, key).isPresent()) {
            return;
        }
        String data = json.write(new Observed(line.product(), line.variant(), HexFormat.of().formatHex(orderKey), marked));
        events.add(new SupplyEventStore.Entry(null, 0, null, ACTOR, key, SupplyJson.sha256(once), SupplyMemoryStore.OBSERVED, null, data, data,
                clock.instant(), new Marks(line.getId(), boxId, line.getMemoryKey(), null)));
    }

    /** «Это не тот товар»: the link no longer chooses anything, and everything it might have chosen is named. */
    public MemoryRevocation revoke(long id, UUID key, Long version, long lineId, String reason) {
        String why = SupplyReason.required(reason);
        SupplyMutation done = commands.run(id, new Command(key, version, SupplyMemoryStore.REVOKED, lineId + "|" + why), s -> {
            access.requireChange(s);
            byte[] words = lineOf(id, lineId).getMemoryKey();
            if (words == null || !store.known(words)) {
                throw new DomainException.Conflict(SupplyError.ALREADY_REVOKED);
            }
            forgotten(s, words);
            return Outcome.of(SupplyChange.note(null)).because(why).marked(new Marks(lineId, null, words, null));
        });
        byte[] words = lineOf(id, lineId).getMemoryKey();
        return new MemoryRevocation(done, words == null ? List.of() : store.linked(words).stream()
                .map(l -> new LinkedSupply(String.valueOf(l.id()), l.title(), Supply.Phase.valueOf(l.phase()))).toList());
    }

    /** The words are taken back by the event of the running command: the drafts that relied on them are reviewed after it. */
    void forgotten(Supply s, byte[] words) {
        after.publish(new MemoryRevoked(HexFormat.of().formatHex(words), s.getId(), s.getVersion() + 1));
    }

    private SupplyLine lineOf(long supplyId, long lineId) {
        return lines.findById(lineId).filter(l -> l.getSupplyId() == supplyId).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    @OnCommitted
    void onRevoked(MemoryRevoked e) {
        worker.execute(() -> store.linked(HexFormat.of().parseHex(e.words())).stream().filter(l -> Supply.Phase.valueOf(l.phase()).draft())
                .map(Linked::id).forEach(id -> again(id, e)));
    }

    private void again(long supplyId, MemoryRevoked e) {
        try {
            commands.system(supplyId, "memory-revoked:" + e.supplyId() + ":" + e.version() + ":" + supplyId, "REVIEW", s -> {
                if (!s.getPhase().draft()) {
                    return Outcome.same();
                }
                review.run(s, json.read(s.getDetails(), SupplyDetails.class));
                return Outcome.of(SupplyChange.note(null));
            });
        } catch (RuntimeException ex) {
            log.warn("supply {}: the review after a revoked memory failed: {}", supplyId, ex.toString());
        }
    }
}
