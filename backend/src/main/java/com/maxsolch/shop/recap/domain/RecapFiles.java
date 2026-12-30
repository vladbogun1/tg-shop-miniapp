package com.maxsolch.shop.recap.domain;

import java.util.Optional;

/** Where the ready pages of the year recap live: one page per year and admin. */
public interface RecapFiles {

    /** False also when the storage does not answer: the recap is a treat, it must not break the panel. */
    boolean exists(int year, long adminId);

    /** The page, or empty when this admin has none. */
    Optional<String> read(int year, long adminId);

    /** Stores the page or replaces it. */
    void write(int year, long adminId, String html);
}
