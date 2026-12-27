package com.maxsolch.shop.whatsnew.app;

import com.maxsolch.shop.platform.config.RunningVersion;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNoteDto;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNoteItemDto;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNotesDto;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.UnseenReleasesDto;
import com.maxsolch.shop.whatsnew.domain.ReleaseNote;
import com.maxsolch.shop.whatsnew.domain.ReleaseNoteContent;
import com.maxsolch.shop.whatsnew.domain.ReleaseVersion;
import com.maxsolch.shop.whatsnew.infra.ReleaseNoteStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/** Reading the release notes: the history, and what this admin has not seen yet. */
@Service
public class ReleaseNotes {

    static final int PAGE = 20;
    static final int MAX = 500;

    private final ReleaseNoteStore store;
    private final RunningVersion running;
    private final CurrentActor actor;
    private final Clock clock;

    ReleaseNotes(ReleaseNoteStore store, RunningVersion running, CurrentActor actor, Clock clock) {
        this.store = store;
        this.running = running;
        this.actor = actor;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReleaseNotesDto list(Integer limit) {
        int size = limit == null ? PAGE : Math.clamp(limit, 1, MAX);
        long upTo = upTo();
        long lastId = store.latest(upTo).map(ReleaseNote::id).orElse(0L);
        long seen = seenBy(lastId);
        List<ReleaseNote> found = store.page(upTo, size + 1);
        List<ReleaseNoteDto> notes = found.stream().limit(size).map(n -> dto(n, n.id() > seen)).toList();
        return new ReleaseNotesDto(notes, lastId, found.size() > size);
    }

    @Transactional(readOnly = true)
    public UnseenReleasesDto unseen() {
        long upTo = upTo();
        Optional<ReleaseNote> latest = store.latest(upTo);
        long lastId = latest.map(ReleaseNote::id).orElse(0L);
        int count = store.countAfter(seenBy(lastId), upTo);
        return new UnseenReleasesDto(count, lastId, count == 0 ? null : latest.map(n -> n.content().title()).orElse(null));
    }

    /** A number beyond the last visible note is cut to it: it would silence the notes to come. */
    @Transactional
    public void markSeen(long noteId) {
        long lastId = store.latest(upTo()).map(ReleaseNote::id).orElse(0L);
        store.markSeen(actor.userId(), Math.clamp(noteId, 0L, lastId), clock.instant());
    }

    /** An admin who never looked is told about the last release only, not about the whole history. */
    private long seenBy(long lastId) {
        return store.lastSeen(actor.userId()).orElse(lastId - 1);
    }

    /** Without a release tag (a local run, a stand on a branch) every note is visible. */
    private long upTo() {
        return running.imageTag().flatMap(ReleaseVersion::parse).map(ReleaseVersion::order).orElse(Long.MAX_VALUE);
    }

    static ReleaseNoteDto dto(ReleaseNote n, boolean unseen) {
        ReleaseNoteContent c = n.content();
        List<ReleaseNoteItemDto> items = c.items().stream()
                .map(i -> new ReleaseNoteItemDto(i.kind(), i.areas(), i.title(), i.text())).toList();
        return new ReleaseNoteDto(n.version(), n.releasedOn(), c.title(), c.summary(), items, c.attention(), c.before(),
                c.after(), unseen);
    }
}
