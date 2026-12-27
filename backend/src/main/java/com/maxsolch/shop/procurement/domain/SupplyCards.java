package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The cards the supply will add to the shop, before they exist there: which lines make them (counted by every review) and what the
 * AI has prepared for them. What a person typed is not here: it is a fact like any other and always stands above the AI.
 *
 * @param works by the key of the card; the work of a card that is no longer there waits for it to come back
 * @param busy  something is being prepared: the timer looks only at such supplies
 */
public record SupplyCards(List<CardGroup> groups, Map<String, Work> works, boolean busy) {

    public static final SupplyCards NONE = new SupplyCards(null, null, false);

    /** What the AI is asked for; each can be made again alone. */
    public enum Part { TITLE, BRAND, CATEGORY, TEXT, SPECS, PHOTOS }

    public enum State { WAITING, WORKING, DONE, FAILED }

    /** What the AI offers. The languages are ru, uk and en. */
    public record Offer(String categorySlug, String categoryId, String brand, Map<String, Object> specs, Map<String, Integer> confidence,
                        Integer overall, Map<String, String> title, Map<String, String> description, Map<String, String> conditionNote,
                        List<String> sources, List<String> photos, Map<String, String> fieldSources, String notes) {

        /** This offer with the asked parts of a newer one; an empty new part takes nothing away. */
        Offer with(Offer n, Set<Part> parts) {
            boolean specsToo = parts.contains(Part.SPECS) && n.specs != null && !n.specs.isEmpty();
            boolean categoryToo = parts.contains(Part.CATEGORY) && n.categoryId != null;
            return new Offer(categoryToo ? n.categorySlug : categorySlug, categoryToo ? n.categoryId : categoryId,
                    parts.contains(Part.BRAND) && n.brand != null ? n.brand : brand, specsToo ? n.specs : specs, specsToo ? n.confidence : confidence,
                    specsToo ? n.overall : overall, parts.contains(Part.TITLE) && filled(n.title) ? n.title : title,
                    parts.contains(Part.TEXT) && filled(n.description) ? n.description : description, conditionNote,
                    n.sources == null || n.sources.isEmpty() ? sources : n.sources,
                    parts.contains(Part.PHOTOS) && n.photos != null && !n.photos.isEmpty() ? n.photos : photos, specsToo ? n.fieldSources : fieldSources,
                    n.notes);
        }

        private static boolean filled(Map<String, String> m) {
            return m != null && !m.isEmpty();
        }
    }

    /**
     * @param adminId  who asked: the task runs in this name
     * @param job      null — not started yet
     * @param error    why there is no answer, in words
     * @param offer    what counts now
     * @param previous what the last answer replaced
     */
    public record Work(State state, long adminId, Set<Part> parts, Long job, String error, Offer offer, Offer previous) {

        public boolean active() {
            return state == State.WAITING || state == State.WORKING;
        }

        public Work started(long jobId) {
            return new Work(State.WORKING, adminId, parts, jobId, null, offer, previous);
        }

        public Work failed(String why) {
            return new Work(State.FAILED, adminId, parts, job, why, offer, previous);
        }

        public Work done(Offer fresh) {
            return new Work(State.DONE, adminId, parts, job, null, offer == null ? fresh : offer.with(fresh, parts), offer);
        }
    }

    public SupplyCards {
        groups = groups == null ? List.of() : List.copyOf(groups);
        works = works == null ? Map.of() : Map.copyOf(works);
        busy = works.values().stream().anyMatch(Work::active);
    }

    public Optional<CardGroup> group(String key) {
        return groups.stream().filter(g -> g.key().equals(key)).findFirst();
    }

    public SupplyCards of(List<CardGroup> next) {
        return new SupplyCards(next, works, busy);
    }

    public SupplyCards ask(String key, long adminId, Set<Part> parts) {
        Work was = works.get(key);
        return put(key, new Work(State.WAITING, adminId, parts, null, null, was == null ? null : was.offer, was == null ? null : was.previous));
    }

    /** The answer of a stopped task finds no work that waits for it. */
    public SupplyCards stop(String key) {
        Work was = works.get(key);
        if (was == null || !was.active()) {
            return this;
        }
        Map<String, Work> m = new HashMap<>(works);
        if (was.offer == null) {
            m.remove(key);
        } else {
            m.put(key, new Work(State.DONE, was.adminId, was.parts, null, null, was.offer, was.previous));
        }
        return new SupplyCards(groups, m, false);
    }

    public SupplyCards put(String key, Work w) {
        Map<String, Work> m = new HashMap<>(works);
        m.put(key, w);
        return new SupplyCards(groups, m, false);
    }
}
