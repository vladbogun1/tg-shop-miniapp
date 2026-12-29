package com.maxsolch.shop.preorder.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.preorder.app.PreorderDtos.SubscriberDto;
import com.maxsolch.shop.preorder.domain.PreorderError;
import com.maxsolch.shop.procurement.app.SupplyCommands;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyMutation;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * The people waiting for the goods of a supply. It is here and not in procurement because the queue stands above it; the removal is a
 * command of the supply all the same: done once for its key and kept in its history, without the name of the person.
 */
@Service
public class SupplyQueue {

    private static final int REASON_MAX = 150;                          // with the name of the admin it fits into close_reason

    private final SupplyCommands commands;
    private final PreorderQueueAdmin queues;
    private final CurrentActor actor;
    private final AdminDirectory admins;

    public SupplyQueue(SupplyCommands commands, PreorderQueueAdmin queues, CurrentActor actor, AdminDirectory admins) {
        this.commands = commands;
        this.queues = queues;
        this.actor = actor;
        this.admins = admins;
    }

    /** @param lineId null — of the whole supply */
    public List<SubscriberDto> waiting(long id, Long lineId) {
        return queues.subscribersOfSupply(id, lineId);
    }

    public SupplyMutation remove(long id, long place, UUID key, Long version, String reason) {
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty() || why.length() > REASON_MAX) {
            throw new DomainException.BadRequest(SupplyError.REASON_REQUIRED);
        }
        return commands.run(id, new Command(key, version, "QUEUE_REMOVE", List.of(place, why)), s -> {
            // somebody who has just bought it, or whose time is over, is not there any more
            if (queues.subscribersOfSupply(id, null).stream().noneMatch(p -> p.id() == place)) {
                throw new DomainException.NotFound(PreorderError.QUEUE_ENTRY_NOT_FOUND);
            }
            String by = admins.displayName(actor.userId()).map(n -> " (" + n.substring(0, Math.min(60, n.length())) + ")").orElse("");
            if (!queues.takeOff(place, "убран админом" + by + ": " + why)) {
                throw new DomainException.Conflict(SupplyError.HOLD_CONFLICT);
            }
            return Outcome.of(SupplyChange.note("#" + place)).because(why);
        });
    }
}
