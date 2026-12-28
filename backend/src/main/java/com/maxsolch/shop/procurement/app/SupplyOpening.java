package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore.Head;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** The batch of the accounting for a supply whose order is fixed. */
@Component
class SupplyOpening {

    private final SupplyBatchStore batches;
    private final SettingsService settings;
    private final CurrentActor actor;
    private final AdminDirectory admins;

    SupplyOpening(SupplyBatchStore batches, SettingsService settings, CurrentActor actor, AdminDirectory admins) {
        this.batches = batches;
        this.settings = settings;
        this.actor = actor;
        this.admins = admins;
    }

    /** The one it had, when the supply was taken back to the check. */
    void open(Supply s, Instant now) {
        Long before = s.getBatchId();
        Head h = new Head(before == null ? s.getId() : before, s.getTitle(), s.getSupplierId(), s.getTransport().name(), s.isPreorderEnabled(),
                settings.getInt(ProcurementSettings.PREORDER_HOLD_HOURS), admins.displayName(actor.userId()).orElse(null));
        if (before == null) {
            s.fixed(batches.open(h, now));
        } else {
            batches.reopen(h);
            s.fixed(before);
        }
    }
}
