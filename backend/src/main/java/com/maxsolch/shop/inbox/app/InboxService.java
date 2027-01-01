package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.domain.InboxError;
import com.maxsolch.shop.inbox.domain.InboxItemType;
import com.maxsolch.shop.inbox.domain.InboxMark;
import com.maxsolch.shop.inbox.infra.InboxStore;

import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.analytics.app.AdminMetricsService;
import com.maxsolch.shop.analytics.app.MetricsDtos.ReorderRow;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.inbox.app.InboxDtos.DismissRequest;
import com.maxsolch.shop.inbox.app.InboxDtos.Inbox;
import com.maxsolch.shop.inbox.app.InboxDtos.RestoreRequest;
import com.maxsolch.shop.inbox.app.InboxDtos.SnoozeRequest;
import com.maxsolch.shop.inbox.app.InboxDtos.SnoozeResult;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.site.app.SiteRevalidator;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.error.ErrorCode;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * The admin «Внимание» screen: everything waiting for the owner, in one place.
 *
 * <p>Rows are computed on every request from orders, chats, stock and the site's rebuild status
 * ({@link InboxRules}); only the owner's «Отложить» / «Разобрано» marks are stored.
 */
@Slf4j
@Service
public class InboxService {

    /** «Отложить»: the three choices the UI offers. */
    public enum SnoozePreset {
        HOUR,
        /** Until 9:00 shop time — tomorrow's, or today's when it is still night. */
        TOMORROW,
        DAYS3
    }

    /** Before this hour «до завтра 9:00» means this morning: it is still night. */
    static final int NIGHT_ENDS_HOUR = 5;
    static final LocalTime MORNING = LocalTime.of(9, 0);
    private static final int MAX_ID = 80;
    private static final int MAX_VERSION = 64;

    private final InboxStore store;
    private final AdminMetricsService metrics;
    private final SiteRevalidator site;
    private final SettingsService settings;
    private final AdminAuditService audit;
    private final ZoneId zone;
    private final Clock clock;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    /** Modules that add rows of their own kind (reviews, support threads). */
    private final List<InboxExtraSource> extraSources;

    public InboxService(InboxStore store, AdminMetricsService metrics, SiteRevalidator site,
                        SettingsService settings, AdminAuditService audit, ShopZone shopZone,
                        Clock clock, CurrentActor actor, AdminDirectory admins, List<InboxExtraSource> extraSources) {
        this.store = store;
        this.metrics = metrics;
        this.site = site;
        this.settings = settings;
        this.audit = audit;
        this.zone = shopZone.zone();
        this.clock = clock;
        this.actor = actor;
        this.admins = admins;
        this.extraSources = extraSources == null ? List.of() : List.copyOf(extraSources);
    }

    /**
     * Not transactional on purpose: plain reads, and a failing stock calculation (its own
     * transactional loader) must not mark a shared transaction rollback-only.
     */
    public Inbox inbox() {
        Instant now = clock.instant();
        InboxRules.Thresholds t = new InboxRules.Thresholds(
                settings.getInt(InboxSettings.INBOX_NEW_STALE_HOURS),
                settings.getInt(InboxSettings.INBOX_APPROVED_STALE_HOURS));
        InboxStore.ChatReader reader = chatReader();
        InboxFacts facts = new InboxFacts(now,
                store.candidateOrders(
                        now.minus(Duration.ofHours(t.newStaleHours())),
                        now.minus(Duration.ofHours(t.approvedStaleHours())),
                        now.minus(Duration.ofDays(InboxRules.RETURNS_DAYS)), reader),
                store.unreadChats(reader),
                runningOut(),
                site.status());
        return InboxRules.build(facts, store.marks(), t, extraItems(now));
    }

    private List<InboxDtos.Item> extraItems(Instant now) {
        List<InboxDtos.Item> out = new java.util.ArrayList<>();
        for (InboxExtraSource source : extraSources) {
            try {
                out.addAll(source.items(now));
            } catch (Exception e) {
                log.warn("Inbox: extra rows unavailable from {}: {}", source.getClass().getSimpleName(), e.getMessage());
            }
        }
        return out;
    }

    /** «Отложить»: hides the row until the preset time, or until its event changes. */
    @Transactional
    public SnoozeResult snooze(SnoozeRequest req) {
        if (req == null) {
            throw new DomainException.BadRequest(InboxError.EMPTY_REQUEST);
        }
        InboxItemType type = type(req.type());
        String entityId = entityId(req.entityId());
        String version = version(req.version());
        SnoozePreset preset;
        try {
            preset = SnoozePreset.valueOf(req.preset() == null ? "" : req.preset().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new DomainException.BadRequest(InboxError.INBOX_BAD_PRESET, String.valueOf(req.preset()));
        }
        Instant now = clock.instant();
        Instant until = until(preset, now, zone);
        store.purge(now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(90)));
        store.upsert(new InboxMark(type, entityId, version, InboxMark.Kind.SNOOZED, until),
                currentAdminId(), audit.currentAdminName(), now);
        return new SnoozeResult(until);
    }

    /** «Разобрано» (informational rows only); written to the admin journal. */
    @Transactional
    public void dismiss(DismissRequest req) {
        if (req == null) {
            throw new DomainException.BadRequest(InboxError.EMPTY_REQUEST);
        }
        InboxItemType type = type(req.type());
        if (!type.dismissible()) {
            throw new DomainException.BadRequest(InboxError.INBOX_NOT_DISMISSIBLE);
        }
        String entityId = entityId(req.entityId());
        String version = version(req.version());
        Instant now = clock.instant();
        store.purge(now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(90)));
        store.upsert(new InboxMark(type, entityId, version, InboxMark.Kind.DISMISSED, null),
                currentAdminId(), audit.currentAdminName(), now);
        audit.record("INBOX_DISMISS", type.auditEntityType(), auditEntityId(type, entityId),
                "«Внимание» → " + type.title() + ": разобрано" + orderSuffix(type, entityId));
    }

    /** Undo of «Отложить» / «Разобрано»: the row is back right away. */
    @Transactional
    public void restore(RestoreRequest req) {
        if (req == null) {
            throw new DomainException.BadRequest(InboxError.EMPTY_REQUEST);
        }
        InboxItemType type = type(req.type());
        String entityId = entityId(req.entityId());
        InboxMark removed = store.delete(type, entityId);
        if (removed != null && removed.kind() == InboxMark.Kind.DISMISSED) {
            audit.record("INBOX_RESTORE", type.auditEntityType(), auditEntityId(type, entityId),
                    "«Внимание» → " + type.title() + ": возвращено" + orderSuffix(type, entityId));
        }
    }

    // ------------------------------------------------------------------ helpers

    /** End of a snooze started at {@code now}. */
    static Instant until(SnoozePreset preset, Instant now, ZoneId zone) {
        return switch (preset) {
            case HOUR -> now.plus(Duration.ofHours(1));
            case DAYS3 -> now.plus(Duration.ofDays(3));
            case TOMORROW -> {
                ZonedDateTime local = now.atZone(zone);
                LocalDate day = local.getHour() < NIGHT_ENDS_HOUR ? local.toLocalDate() : local.toLocalDate().plusDays(1);
                yield day.atTime(MORNING).atZone(zone).toInstant();
            }
        };
    }

    private List<ReorderRow> runningOut() {
        try {
            return metrics.runningOut();
        } catch (Exception e) {
            // Stock is the least urgent group: a metrics failure must not take the whole screen down.
            log.warn("Inbox: running-out stock unavailable: {}", e.getMessage());
            return List.of();
        }
    }

    private static InboxItemType type(String raw) {
        InboxItemType type = InboxItemType.parse(raw);
        if (type == null) {
            throw new DomainException.BadRequest(InboxError.INBOX_BAD_TYPE, raw);
        }
        return type;
    }

    private static String entityId(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_ID) {
            throw new DomainException.BadRequest(InboxError.INBOX_BAD_ENTITY);
        }
        return raw.trim();
    }

    private static String version(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_VERSION) {
            throw new DomainException.BadRequest(InboxError.INBOX_BAD_VERSION);
        }
        return raw.trim();
    }

    /** Product rows are {@code productId[:variantId]}; the journal links to the product. */
    private static String auditEntityId(InboxItemType type, String entityId) {
        if ("PRODUCT".equals(type.auditEntityType())) {
            int colon = entityId.indexOf(':');
            return colon < 0 ? entityId : entityId.substring(0, colon);
        }
        return "SITE".equals(type.auditEntityType()) ? null : entityId;
    }

    private static String orderSuffix(InboxItemType type, String entityId) {
        return "ORDER".equals(type.auditEntityType()) ? " (заказ #" + InboxRules.shortId(entityId) + ")" : "";
    }

    /** Chats are unread per admin; null in the background, where nobody acts. */
    private InboxStore.ChatReader chatReader() {
        Long me = currentAdminId();
        return me == null ? null : new InboxStore.ChatReader(me, admins.memberSince(me));
    }

    private Long currentAdminId() {
        return actor.isPresent() ? actor.userId() : null;
    }
}
