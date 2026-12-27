package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyError;
import org.springframework.stereotype.Component;

/**
 * Who may do what with a supply: every admin sees what is coming; the one who brought it, or «Финансы», changes it; what we pay —
 * and the pictures, where it is printed — is only for «Финансы».
 */
@Component
class SupplyAccess {

    private final AdminAccess rights;
    private final CurrentActor actor;

    SupplyAccess(AdminAccess rights, CurrentActor actor) {
        this.rights = rights;
        this.actor = actor;
    }

    boolean finance() {
        return rights.canSeeFinance(actor.userId());
    }

    void requireFinance() {
        if (!finance()) {
            throw new DomainException.Forbidden(SupplyError.FINANCE_ONLY);
        }
    }

    boolean mayChange(Supply s) {
        return Long.valueOf(actor.userId()).equals(s.getOwnerId()) || finance();
    }

    void requireChange(Supply s) {
        if (!mayChange(s)) {
            throw new DomainException.Forbidden(SupplyError.NOT_OWNER);
        }
    }

    /** The goods and the money of a draft; a fixed order is changed by corrections. */
    void requireDraft(Supply s) {
        requireChange(s);
        if (!s.getPhase().draft()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }
}
