package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkCreate;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkPatch;
import com.maxsolch.shop.marketing.domain.AdCode;
import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.domain.AdTarget;
import com.maxsolch.shop.marketing.domain.MarketingError;
import com.maxsolch.shop.marketing.infra.AdLinkStore;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The generator of marked links. A link is never deleted, only archived: its ad may still bring people. */
@Service
public class AdLinks {

    private static final int MAX_NAME = 120;
    private static final Set<String> LOCALES = Set.of("uk", "ru", "en");
    private static final int CODE_ATTEMPTS = 5;

    private final AdLinkStore store;
    private final AdLinkUrls urls;
    private final CurrentActor actor;
    private final AdminAuditService audit;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    AdLinks(AdLinkStore store, AdLinkUrls urls, CurrentActor actor, AdminAuditService audit, Clock clock) {
        this.store = store;
        this.urls = urls;
        this.actor = actor;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AdLinkDto> list() {
        return urls.describe(store.all());
    }

    @Transactional
    public AdLinkDto create(AdLinkCreate in) {
        if (in.placement() == null || in.target() == null) {
            throw new DomainException.BadRequest(MarketingError.TARGET_NOT_FOUND);
        }
        String requestId = in.requestId() == null || in.requestId().isBlank() || in.requestId().length() > 64
                ? null : in.requestId().trim();
        String name = name(in.name());
        byte[] targetId = targetId(in);
        String query = in.target() == AdTarget.SEARCH ? query(in.targetQuery()) : null;
        String locale = LOCALES.contains(in.locale()) ? in.locale() : "uk";
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i < CODE_ATTEMPTS; i++) {
            Optional<AdLink> made = requestId == null ? Optional.empty() : store.byRequest(requestId);
            if (made.isPresent()) {
                return describe(made.get());
            }
            AdLink link = new AdLink(0, AdCode.next(random), name, in.placement(), in.target(), targetId, query, locale,
                    false, now, null);
            if (store.insert(link, requestId, actor.userId())) {
                audit.record("AD_LINK_CREATE", "AD_LINK", link.code(), "рекламная ссылка: " + name);
                return describe(link);
            }
        }
        throw new IllegalStateException("no free ad code after " + CODE_ATTEMPTS + " attempts");
    }

    @Transactional
    public AdLinkDto update(String code, AdLinkPatch in) {
        AdLink link = get(code);
        if (link.system()) {
            throw new DomainException.BadRequest(MarketingError.SYSTEM_LINK);
        }
        String name = in.name() == null ? link.name() : name(in.name());
        Instant archivedAt = link.archivedAt();
        if (in.archived() != null && in.archived() != (archivedAt != null)) {
            archivedAt = in.archived() ? clock.instant() : null;
        }
        store.update(link.id(), name, archivedAt);
        audit.record("AD_LINK_UPDATE", "AD_LINK", code, "рекламная ссылка: " + name
                + (archivedAt != null ? " (в архиве)" : ""));
        return describe(get(code));
    }

    AdLink get(String code) {
        return Optional.ofNullable(AdCode.clean(code)).flatMap(store::byCode)
                .orElseThrow(() -> new DomainException.NotFound(MarketingError.LINK_NOT_FOUND));
    }

    private AdLinkDto describe(AdLink link) {
        return urls.describe(List.of(link)).getFirst();
    }

    private byte[] targetId(AdLinkCreate in) {
        if (in.target() != AdTarget.PRODUCT && in.target() != AdTarget.CATEGORY) {
            return null;
        }
        try {
            byte[] id = UuidUtil.toBytes(in.targetId());
            if (id != null && urls.exists(in.target(), id)) {
                return id;
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            // not an id: same answer as for an id nobody has
        }
        throw new DomainException.BadRequest(MarketingError.TARGET_NOT_FOUND);
    }

    private static String query(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new DomainException.BadRequest(MarketingError.TARGET_NOT_FOUND);
        }
        return cut(raw.trim());
    }

    private static String name(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new DomainException.BadRequest(MarketingError.NAME_REQUIRED);
        }
        return cut(raw.trim());
    }

    private static String cut(String s) {
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }
}
