package com.maxsolch.shop.whatsnew.domain;

import java.util.List;

/**
 * The text of a release note, stored as JSON. Plain text only: the admin app draws the layout, so nothing here is
 * markup. {@code before}/{@code after} come together or are both null.
 */
public record ReleaseNoteContent(String title, String summary, List<Item> items, List<String> attention,
                                 String before, String after) {

    public enum Kind { NEW, CHANGED, FIXED }

    /** Where the change is visible; {@code INTERNAL} — nowhere, the shop works the same. */
    public enum Area { ADMIN, SITE, MINI_APP, BOT, INTERNAL }

    public record Item(Kind kind, List<Area> areas, String title, String text) {
    }
}
