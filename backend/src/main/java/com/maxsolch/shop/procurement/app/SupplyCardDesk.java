package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiServerJobs;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCards;
import com.maxsolch.shop.procurement.domain.SupplyCards.Part;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** «Подготовить карточки»: asks the AI for the whole card or for one part of it again. The timer ({@link SupplyCardWork}) does the rest. */
@Service
public class SupplyCardDesk {

    private static final int AT_ONCE = 30;

    /** @param parts empty — everything */
    public record CardsCommand(List<String> cards, Set<Part> parts) {
    }

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyProjection projection;
    private final SupplyJson json;
    private final CurrentActor actor;
    private final AiServerJobs jobs;

    public SupplyCardDesk(SupplyCommands commands, SupplyAccess access, SupplyProjection projection, SupplyJson json, CurrentActor actor,
                          AiServerJobs jobs) {
        this.commands = commands;
        this.access = access;
        this.projection = projection;
        this.json = json;
        this.actor = actor;
        this.jobs = jobs;
    }

    /** What is being prepared already is left alone; what a person typed is not touched by any answer. */
    public SupplyMutation generate(long id, UUID key, Long version, CardsCommand c) {
        Set<Part> parts = c.parts() == null || c.parts().isEmpty() ? EnumSet.allOf(Part.class) : c.parts();
        return commands.run(id, new Command(key, version, "CARDS", c), s -> {
            access.requireDraft(s);
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            SupplyCards next = d.cards();
            for (CardGroup g : asked(d, c.cards())) {
                Work w = next.works().get(g.key());
                if (w == null || !w.active()) {
                    next = next.ask(g.key(), actor.userId(), parts);
                }
            }
            return write(s, d, next);
        });
    }

    /** The task is told to stop, and its answer would find nobody waiting. */
    public SupplyMutation stop(long id, UUID key, Long version, CardsCommand c) {
        List<Long> running = new ArrayList<>();
        SupplyMutation done = commands.run(id, new Command(key, version, "CARDS_STOP", c), s -> {
            access.requireDraft(s);
            running.clear();                // the work may be begun again after a deadlock
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            SupplyCards next = d.cards();
            for (CardGroup g : asked(d, c.cards())) {
                Work w = next.works().get(g.key());
                if (w != null && w.active()) {
                    running.add(w.job());
                    next = next.stop(g.key());
                }
            }
            return write(s, d, next);
        });
        running.stream().filter(Objects::nonNull).forEach(jobs::cancel);
        return done;
    }

    private Outcome write(Supply s, SupplyDetails d, SupplyCards next) {
        if (next.equals(d.cards())) {
            return Outcome.same();
        }
        projection.headline(s, d.cards(next), null, s.getSupplierId());
        return Outcome.of(SupplyChange.note(null));
    }

    private static List<CardGroup> asked(SupplyDetails d, List<String> keys) {
        if (keys == null || keys.isEmpty() || keys.size() > AT_ONCE) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return keys.stream().distinct().map(k -> d.cards().group(k).filter(g -> g.productId() == null)
                .orElseThrow(() -> new DomainException.Conflict(SupplyError.CARD_GONE))).toList();
    }
}
