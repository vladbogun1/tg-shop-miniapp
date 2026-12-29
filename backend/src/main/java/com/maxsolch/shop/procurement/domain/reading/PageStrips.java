package com.maxsolch.shop.procurement.domain.reading;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Overlap;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages.Picture;

import java.util.ArrayList;
import java.util.List;

/**
 * What the readers are shown of a document. A long screenshot is cut into strips about as tall as a phone screen, so
 * that shrinking it for the AI does not make the text unreadable. Neighbouring strips share a fifth of their height;
 * that overlap is known exactly, so goods seen on both are one line without any question.
 */
public final class PageStrips {

    /** Taller than this (height to width) is cut. A phone screenshot is 2.2. */
    private static final double LONG = 2.4;
    private static final double STRIP = 2.0;
    private static final double SHARED = 0.2;
    private static final int WHOLE = 10_000;
    /** What the box of a row may miss: the AI draws it by eye. */
    private static final double MARGIN = 0.4;
    private static final int LEAST = 1400;

    /** A part of a picture; {@code top} and {@code bottom} in ten-thousandths of the turned height, always full width. */
    public record Strip(String pageId, long fileId, int turns, int top, int bottom) {
    }

    private PageStrips() {
    }

    public static List<Strip> of(SupplyPages pages) {
        return pages.pages().stream().flatMap(p -> of(p).stream()).toList();
    }

    static List<Strip> of(Picture p) {
        String id = "p" + p.fileId();
        double tall = p.turnedHeight() / (double) p.turnedWidth();
        if (tall <= LONG) {
            return List.of(new Strip(id, p.fileId(), p.turns(), 0, WHOLE));
        }
        int n = 1 + (int) Math.ceil((tall - STRIP) / (STRIP * (1 - SHARED)) - 1e-9);
        double height = STRIP / tall;
        List<Strip> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double top = (1 - height) * i / (n - 1);
            out.add(new Strip(id + "s" + (i + 1), p.fileId(), p.turns(), (int) Math.floor(top * WHOLE),
                    Math.min(WHOLE, (int) Math.ceil((top + height) * WHOLE))));
        }
        return List.copyOf(out);
    }

    /** The parts of one picture two strips both show. */
    public static List<Overlap> overlaps(SupplyPages pages) {
        List<Overlap> out = new ArrayList<>();
        for (Picture p : pages.pages()) {
            List<Strip> s = of(p);
            for (int i = 1; i < s.size(); i++) {
                Strip up = s.get(i - 1);
                Strip low = s.get(i);
                out.add(new Overlap(up.pageId(), low.pageId(), 1000 * (low.top() - up.top()) / (up.bottom() - up.top()),
                        1000 * (up.bottom() - low.top()) / (low.bottom() - low.top())));
            }
        }
        return List.copyOf(out);
    }

    /** The row with some room around it, as a part of the original picture under a name of its own. */
    static Strip around(Strip strip, Box row, String pageId) {
        int height = strip.bottom() - strip.top();
        int top = strip.top() + height * row.top() / 1000;
        int bottom = strip.top() + height * row.bottom() / 1000;
        int margin = Math.max((int) ((bottom - top) * MARGIN), (LEAST - (bottom - top)) / 2);
        return new Strip(pageId, strip.fileId(), strip.turns(), Math.max(0, top - margin), Math.min(WHOLE, bottom + margin));
    }
}
