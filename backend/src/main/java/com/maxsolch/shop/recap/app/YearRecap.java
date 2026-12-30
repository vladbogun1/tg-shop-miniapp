package com.maxsolch.shop.recap.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.recap.app.RecapDtos.RecapPageDto;
import com.maxsolch.shop.recap.app.RecapDtos.RecapStatusDto;
import com.maxsolch.shop.recap.domain.RecapError;
import com.maxsolch.shop.recap.domain.RecapFiles;
import org.springframework.stereotype.Service;

/**
 * «Итоги года»: every admin has an own page, and reads only that one — whose page it is comes from the session, never
 * from the request. The pages hold turnover and personal numbers, so they are uploaded here and are not in the repository.
 */
@Service
public class YearRecap {

    static final int MAX_CHARS = 4_000_000;
    private static final int FIRST_YEAR = 2026;
    private static final int LAST_YEAR = 2100;

    private final RecapFiles files;
    private final CurrentActor actor;
    private final AdminAuditService audit;

    YearRecap(RecapFiles files, CurrentActor actor, AdminAuditService audit) {
        this.files = files;
        this.actor = actor;
        this.audit = audit;
    }

    public RecapStatusDto status(int year) {
        return new RecapStatusDto(files.exists(year, actor.userId()));
    }

    public RecapPageDto page(int year) {
        return files.read(year, actor.userId()).map(RecapPageDto::new)
                .orElseThrow(() -> new DomainException.NotFound(RecapError.NOT_FOUND));
    }

    public void publish(int year, long adminId, String html) {
        if (year < FIRST_YEAR || year > LAST_YEAR || html == null || html.isBlank() || html.length() > MAX_CHARS) {
            throw new DomainException.BadRequest(RecapError.PAGE_INVALID);
        }
        files.write(year, adminId, html);
        audit.record("YEAR_RECAP_PUBLISH", "YEAR_RECAP", String.valueOf(year), "админ " + adminId);
    }
}
