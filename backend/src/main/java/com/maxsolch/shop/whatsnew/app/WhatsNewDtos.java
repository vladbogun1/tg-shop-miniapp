package com.maxsolch.shop.whatsnew.app;

import com.maxsolch.shop.whatsnew.domain.ReleaseNoteContent;
import org.springframework.lang.Nullable;

import java.time.LocalDate;
import java.util.List;

/** What the «Что нового» section and the publishing script exchange. */
public final class WhatsNewDtos {

    private WhatsNewDtos() {
    }

    /** {@code unseen}: published after this admin last looked. */
    public record ReleaseNoteDto(String version, LocalDate releasedOn, String title, String summary,
                                 List<ReleaseNoteItemDto> items, List<String> attention, @Nullable String before,
                                 @Nullable String after, boolean unseen) {
    }

    public record ReleaseNoteItemDto(ReleaseNoteContent.Kind kind, List<ReleaseNoteContent.Area> areas, String title,
                                     String text) {
    }

    /** {@code lastId}: what to send back as seen; 0 when there are no notes. {@code hasMore}: older ones exist. */
    public record ReleaseNotesDto(List<ReleaseNoteDto> notes, long lastId, boolean hasMore) {
    }

    /** For the banner. {@code title} of the newest note; null when everything is seen. */
    public record UnseenReleasesDto(int count, long lastId, @Nullable String title) {
    }

    public record ReleasesSeenInput(long lastId) {
    }

    /** A note to publish; the version is in the URL. */
    public record ReleaseNoteInput(LocalDate releasedOn, String title, String summary, List<ReleaseNoteItemDto> items,
                                   List<String> attention, String before, String after) {
    }
}
