package com.maxsolch.shop.procurement.domain.reading;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.Promotion;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.PageReadings;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CloserLook;
import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * One reading of a document from beginning to end: two independent looks at every page, the text recognizer, then a
 * closer look at the rows the readers disagree about. Immutable: each step gives the next state, and what was already
 * read is never lost — neither by a failure of one look nor by the deadline.
 *
 * @param rev    the number of the reading; an answer to another number is ignored
 * @param looked the closer looks were chosen: they are chosen once
 * @param end    how it ended; null — still running
 * @param until  when it is given up; null — {@link #DEADLINE} after the start. The time in the queue of the AI does not count
 */
public record ReadingRound(long rev, Instant startedAt, List<Strip> strips, List<Pass> passes, Map<String, ReadPage> a,
                           Map<String, ReadPage> b, Map<String, OcrPage> ocr, Map<String, Block> closer, boolean looked, End end, Instant until) {

    public static final Duration DEADLINE = Duration.ofMinutes(12);
    /** However long the queue is. */
    static final Duration CEILING = Duration.ofHours(1);
    private static final Duration STEP = Duration.ofMinutes(1);
    /** Pictures the AI takes at once. */
    static final int AT_ONCE = 10;
    static final int CLOSER_LOOKS = 8;
    private static final int ATTEMPTS = 2;

    public enum Kind { A, B, T }

    public enum State { WAITING, RUNNING, DONE, FAILED }

    /** FULL — every look answered; PARTLY — something is missing and is left to a person; STOPPED — by a person. */
    public enum End { FULL, PARTLY, STOPPED }

    /**
     * One task of the AI.
     *
     * @param strips what it is shown
     * @param row    of a closer look: which row it is about
     */
    public record Pass(Kind kind, int no, int attempt, List<Strip> strips, Asked row, Long jobId, State state, String reason) {

        /** The key of the task: the same step after a restart finds the same task. */
        public String key(long supplyId, long documentId, long rev) {
            return "s" + supplyId + "-d" + documentId + "-r" + rev + "-" + kind.name().toLowerCase(java.util.Locale.ROOT) + "-" + no
                    + (attempt > 1 ? "x" + attempt : "");
        }

        public boolean open() {
            return state == State.WAITING || state == State.RUNNING;
        }

        Pass with(Long job, State next, String why) {
            return new Pass(kind, no, attempt, strips, row, job, next, why);
        }
    }

    /** @param at where the row is expected on the picture of the closer look, in thousandths of its height */
    public record Asked(String key, boolean item, int at) {
    }

    public ReadingRound {
        strips = List.copyOf(strips);
        passes = List.copyOf(passes);
        a = Map.copyOf(a);
        b = Map.copyOf(b);
        ocr = Map.copyOf(ocr);
        closer = Map.copyOf(closer);
    }

    public static ReadingRound start(long rev, SupplyPages pages, Instant now) {
        List<Strip> all = PageStrips.of(pages);
        List<Pass> passes = new ArrayList<>();
        for (Kind k : List.of(Kind.A, Kind.B)) {
            for (int i = 0; i * AT_ONCE < all.size(); i++) {
                passes.add(new Pass(k, i + 1, 1, all.subList(i * AT_ONCE, Math.min(all.size(), (i + 1) * AT_ONCE)), null, null, State.WAITING, null));
            }
        }
        return new ReadingRound(rev, now, all, passes, Map.of(), Map.of(), Map.of(), Map.of(), false, null, null);
    }

    /** Looks that are over, one way or the other, of all that were asked for. */
    public int looksDone() {
        return passes.size() - open().size();
    }

    public boolean ended() {
        return end != null;
    }

    public List<Pass> open() {
        return passes.stream().filter(Pass::open).toList();
    }

    public ReadingRound started(Pass p, long jobId) {
        return put(p, p.with(jobId, State.RUNNING, null));
    }

    /** The answer is read. */
    public ReadingRound answered(Pass p, Reading r) {
        ReadingRound next = put(p, p.with(p.jobId(), State.DONE, null));
        if (p.kind() == Kind.T) {
            Block found = nearest(Promotion.settled(r.pages().getFirst()), p.row());
            Map<String, Block> c = new HashMap<>(closer);
            if (found != null) {
                c.put(p.row().key(), found);
            }
            return new ReadingRound(rev, startedAt, strips, next.passes, a, b, ocr, c, looked, end, until);
        }
        Map<String, ReadPage> read = new HashMap<>(p.kind() == Kind.A ? a : b);
        r.pages().forEach(page -> read.put(page.pageId(), page));
        return new ReadingRound(rev, startedAt, strips, next.passes, p.kind() == Kind.A ? read : a, p.kind() == Kind.B ? read : b, ocr, closer,
                looked, end, until);
    }

    /** The task failed or its answer is of no use: once more, if that may help. */
    public ReadingRound failed(Pass p, String why, boolean again) {
        return again && p.attempt() < ATTEMPTS
                ? put(p, new Pass(p.kind(), p.no(), p.attempt() + 1, p.strips(), p.row(), null, State.WAITING, why))
                : put(p, p.with(p.jobId(), State.FAILED, why));
    }

    /** Pages the recognizer has not seen; only after the readers, whose looks take longer than all of it. */
    public List<Strip> toRecognize() {
        return looked || ended() ? List.of() : strips.stream().filter(s -> !ocr.containsKey(s.pageId())).toList();
    }

    public ReadingRound recognized(OcrPage page) {
        Map<String, OcrPage> m = new HashMap<>(ocr);
        m.put(page.pageId(), page);
        return new ReadingRound(rev, startedAt, strips, passes, a, b, m, closer, looked, end, until);
    }

    public boolean readersDone() {
        return passes.stream().noneMatch(p -> p.kind() != Kind.T && p.open());
    }

    /** @param doubts rows worth a closer look, the most important first */
    public ReadingRound look(List<CloserLook> doubts) {
        List<Pass> all = new ArrayList<>(passes);
        Map<String, Strip> byId = strips.stream().collect(Collectors.toMap(Strip::pageId, s -> s));
        int n = 0;
        for (CloserLook d : doubts) {
            if (n == CLOSER_LOOKS) {
                break;
            }
            n++;
            Strip from = byId.get(d.pageId());
            Strip part = PageStrips.around(from, d.box(), d.pageId() + "t" + n);
            all.add(new Pass(Kind.T, n, 1, List.of(part), new Asked(d.rowKey(), d.item(), at(from, d.box(), part)), null, State.WAITING, null));
        }
        return new ReadingRound(rev, startedAt, strips, all, a, b, ocr, closer, true, end, until);
    }

    private static int at(Strip from, Box row, Strip part) {
        int middle = from.top() + (from.bottom() - from.top()) * (row.top() + row.bottom()) / 2000;
        return 1000 * (middle - part.top()) / (part.bottom() - part.top());
    }

    /** Everything that could be read is read. */
    public ReadingRound finishIfDone() {
        return ended() || !looked || !open().isEmpty() ? this
                : end(passes.stream().allMatch(p -> p.state() == State.DONE) ? End.FULL : End.PARTLY);
    }

    public boolean late(Instant now) {
        return !ended() && now.isAfter(until());
    }

    @Override
    public Instant until() {
        return until == null ? startedAt.plus(DEADLINE) : until;
    }

    /** Every open task still waits for its turn: the time to read begins when one of them does. Moved by whole steps, not at every look. */
    public ReadingRound queued(Instant now) {
        Instant last = startedAt.plus(CEILING);
        Instant next = now.plus(DEADLINE).isBefore(last) ? now.plus(DEADLINE) : last;
        return ended() || next.isBefore(until().plus(STEP)) ? this
                : new ReadingRound(rev, startedAt, strips, passes, a, b, ocr, closer, looked, end, next);
    }

    /** The deadline or a person: what was read stays, the open tasks are given up. */
    public ReadingRound giveUp(End how, String why) {
        ReadingRound r = this;
        for (Pass p : open()) {
            r = r.put(p, p.with(p.jobId(), State.FAILED, why));
        }
        return r.end(how);
    }

    /** Neither reader brought a single block: the AI was off, or every look failed. */
    public boolean blank() {
        return a.values().stream().allMatch(p -> p.blocks().isEmpty()) && b.values().stream().allMatch(p -> p.blocks().isEmpty());
    }

    /** What the review works with, in the order of the pictures. */
    public List<PageReadings> pages() {
        return strips.stream().map(s -> new PageReadings(s.pageId(), a.get(s.pageId()), b.get(s.pageId()), ocr.get(s.pageId()))).toList();
    }

    private ReadingRound end(End how) {
        return new ReadingRound(rev, startedAt, strips, passes, a, b, ocr, closer, looked, how, until);
    }

    private ReadingRound put(Pass old, Pass now) {
        List<Pass> all = new ArrayList<>(passes);
        all.set(all.indexOf(old), now);
        return new ReadingRound(rev, startedAt, strips, all, a, b, ocr, closer, looked, end, until);
    }

    /** The neighbours may be on the picture too: the block of the right kind closest to where the row was seen. */
    private static Block nearest(ReadPage page, Asked row) {
        return page.blocks().stream().filter(b -> (b.kind() == Reading.Kind.ITEM) == row.item())
                .min(Comparator.comparingInt(b -> b.box() == null ? 1000 : Math.abs((b.box().top() + b.box().bottom()) / 2 - row.at()))).orElse(null);
    }
}
