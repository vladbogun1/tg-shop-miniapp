package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Beginning the check of a draft anew from the same pictures, and going back to the former one. */
@Service
public class SupplyRestarting {

    private final SupplyCommands commands;
    private final SupplyRestarts restarts;
    private final SupplyEdits edits;
    private final SupplyDocumentRepository documents;
    private final SupplyAccess access;
    private final SupplyJson json;

    public SupplyRestarting(SupplyCommands commands, SupplyRestarts restarts, SupplyEdits edits, SupplyDocumentRepository documents, SupplyAccess access,
                            SupplyJson json) {
        this.commands = commands;
        this.restarts = restarts;
        this.edits = edits;
        this.documents = documents;
        this.access = access;
        this.json = json;
    }

    /** Whoever does not see what we pay leaves the answers about it as they are. */
    public SupplyMutation restart(long id, UUID key, Long version) {
        return commands.run(id, new Command(key, version, SupplyRestarts.RESTART, null), s -> {
            access.requireDraft(s);
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            if (!restarts.pictured(d, documents.findBySupplyIdOrderById(id))) {
                throw new DomainException.Conflict(SupplyError.NOTHING_TO_READ);
            }
            return edits.apply(s, d, restarts.clean(d, access.finance()));
        });
    }

    public SupplyMutation back(long id, UUID key, Long version) {
        return commands.run(id, new Command(key, version, SupplyRestarts.BACK, null), s -> {
            access.requireDraft(s);
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            return edits.apply(s, d, restarts.former(id, d, access.finance()).orElseThrow(() -> new DomainException.Conflict(SupplyError.NO_FORMER_CHECK)));
        });
    }
}
