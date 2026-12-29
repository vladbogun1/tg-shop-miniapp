package com.maxsolch.shop.staff.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.Texts;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.staff.domain.AdminUser;
import com.maxsolch.shop.staff.domain.LoginMethod;
import com.maxsolch.shop.staff.domain.StaffError;
import com.maxsolch.shop.staff.infra.AdminUserRepository;
import org.springframework.stereotype.Service;

/**
 * A fresh 2FA code for an action a stolen session must not be enough for. A wrong code counts towards the same lock
 * as the sign-in.
 */
@Service
public class AdminStepUp {

    private final AdminUserRepository admins;
    private final CurrentActor actor;
    private final AdminTotp totp;
    private final AdminLockout lockout;
    private final AdminAuditService audit;
    private final AdminSecurityNotifier notifier;

    AdminStepUp(AdminUserRepository admins, CurrentActor actor, AdminTotp totp, AdminLockout lockout,
                AdminAuditService audit, AdminSecurityNotifier notifier) {
        this.admins = admins;
        this.actor = actor;
        this.totp = totp;
        this.lockout = lockout;
        this.audit = audit;
        this.notifier = notifier;
    }

    public void require(String code, ClientInfo client, String what) {
        AdminUser a = admins.findByTelegramUserIdAndActiveTrue(actor.userId())
                .orElseThrow(() -> new DomainException.Unauthorized(StaffError.NOT_AUTHENTICATED));
        if (!a.isTotpEnabled()) {
            throw new DomainException.BadRequest(StaffError.TOTP_NOT_SET);
        }
        lockout.ensureNotLocked(a);
        if (!totp.verifyActive(a, code)) {
            audit.recordFor(a.getTelegramUserId(), "ADMIN_ACCOUNT_FAIL", "AUTH", String.valueOf(a.getTelegramUserId()),
                    "неверный код 2FA: " + what + ", IP " + client.ip());
            lockout.registerFailure(a.getTelegramUserId(), LoginMethod.PASSWORD, client);
            throw new DomainException.BadRequest(StaffError.BAD_CODE);
        }
    }

    /** A word to every main admin: the one who did it included, so a stolen session does not go unnoticed. */
    public void tellOwners(String text) {
        admins.findAll().stream().filter(a -> a.isActive() && a.isSuperAdmin())
                .forEach(a -> notifier.accountNotice(a.getTelegramUserId(), Texts.escHtml(text)));
    }
}
