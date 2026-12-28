package com.maxsolch.shop.procurement.domain;

import java.time.Instant;
import java.util.List;

/**
 * Another supply that became a part of this one; enough to take it out again.
 *
 * @param supply    whose orders they were
 * @param draft     both were still being checked
 * @param documents its orders and pictures
 * @param paid      its expenses, {@code pinned} — the expenses of this supply that until then were paid for all of it
 * @param took      what people said about that supply as a whole and nobody had said about this one: keys of the facts
 */
public record SupplyMerge(long supply, boolean draft, List<Long> documents, List<Paid> paid, List<Paid> pinned, List<String> took, Long by, Instant at,
                          Instant undoneAt) {

    /** @param before {@code allocation_data} it had; null — by value over the whole supply */
    public record Paid(long expense, String before) {
    }

    public SupplyMerge {
        documents = documents == null ? List.of() : List.copyOf(documents);
        paid = paid == null ? List.of() : List.copyOf(paid);
        pinned = pinned == null ? List.of() : List.copyOf(pinned);
        took = took == null ? List.of() : List.copyOf(took);
    }

    public boolean live() {
        return undoneAt == null;
    }

    public SupplyMerge undone(Instant now) {
        return new SupplyMerge(supply, draft, documents, paid, pinned, took, by, at, now);
    }
}
