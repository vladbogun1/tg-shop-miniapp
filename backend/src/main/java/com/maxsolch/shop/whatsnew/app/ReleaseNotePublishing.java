package com.maxsolch.shop.whatsnew.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNoteInput;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNoteItemDto;
import com.maxsolch.shop.whatsnew.domain.ReleaseNoteContent;
import com.maxsolch.shop.whatsnew.domain.ReleaseVersion;
import com.maxsolch.shop.whatsnew.domain.WhatsNewError;
import com.maxsolch.shop.whatsnew.infra.ReleaseNoteStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Publishing a release note. The release script sends it after the rollout; sending the same version again corrects the
 * text. A half-filled note is refused as a whole: the admins must not see it.
 */
@Service
public class ReleaseNotePublishing {

    private static final int MAX_TITLE = 160;
    private static final int MAX_TEXT = 1500;
    private static final int MAX_ITEMS = 40;
    private static final int MAX_ATTENTION = 15;

    private final ReleaseNoteStore store;
    private final AdminAuditService audit;
    private final Clock clock;

    ReleaseNotePublishing(ReleaseNoteStore store, AdminAuditService audit, Clock clock) {
        this.store = store;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public void publish(String tag, ReleaseNoteInput in) {
        ReleaseVersion version = ReleaseVersion.parse(tag)
                .orElseThrow(() -> new DomainException.BadRequest(WhatsNewError.VERSION_INVALID));
        require(in.releasedOn() != null, "releasedOn");
        ReleaseNoteContent content = content(in);
        store.put(version, in.releasedOn(), content, clock.instant());
        audit.record("RELEASE_NOTE_PUBLISH", "RELEASE_NOTE", version.toString(), content.title());
    }

    private static ReleaseNoteContent content(ReleaseNoteInput in) {
        List<ReleaseNoteItemDto> items = in.items() == null ? List.of() : in.items();
        require(!items.isEmpty() && items.size() <= MAX_ITEMS, "items");
        List<String> attention = in.attention() == null ? List.of() : in.attention();
        require(attention.size() <= MAX_ATTENTION, "attention");
        boolean compared = in.before() != null || in.after() != null;
        return new ReleaseNoteContent(
                text(in.title(), MAX_TITLE, "title"),
                text(in.summary(), MAX_TEXT, "summary"),
                items.stream().map(ReleaseNotePublishing::item).toList(),
                attention.stream().map(a -> text(a, MAX_TEXT, "attention")).toList(),
                compared ? text(in.before(), MAX_TEXT, "before") : null,
                compared ? text(in.after(), MAX_TEXT, "after") : null);
    }

    private static ReleaseNoteContent.Item item(ReleaseNoteItemDto i) {
        require(i != null && i.kind() != null, "items.kind");
        require(i.areas() != null && !i.areas().isEmpty() && !i.areas().contains(null), "items.areas");
        return new ReleaseNoteContent.Item(i.kind(), i.areas().stream().distinct().toList(),
                text(i.title(), MAX_TITLE, "items.title"), text(i.text(), MAX_TEXT, "items.text"));
    }

    private static String text(String value, int max, String field) {
        String t = value == null ? "" : value.trim();
        require(!t.isEmpty() && t.length() <= max, field);
        return t;
    }

    private static void require(boolean ok, String field) {
        if (!ok) {
            throw new DomainException.BadRequest(WhatsNewError.NOTE_INVALID, field);
        }
    }
}
