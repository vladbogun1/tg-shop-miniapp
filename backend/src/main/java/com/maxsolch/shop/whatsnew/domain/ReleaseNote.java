package com.maxsolch.shop.whatsnew.domain;

import java.time.LocalDate;

/** One release told to the admins. {@code id} grows in the order of publishing and survives a correction. */
public record ReleaseNote(long id, String version, LocalDate releasedOn, ReleaseNoteContent content) {
}
