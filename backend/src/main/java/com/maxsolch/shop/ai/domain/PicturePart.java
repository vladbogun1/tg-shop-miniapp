package com.maxsolch.shop.ai.domain;

/**
 * What a task looks at (V114): a stored picture, or a strip of a long one, cut out only when the model is asked. The
 * name is what the answer calls it.
 *
 * @param turns clockwise quarter turns to apply before cutting
 */
public record PicturePart(long fileId, String pageId, int turns, Area area) {

    /** A place on the turned picture, in ten-thousandths of its width and height. */
    public record Area(int left, int top, int right, int bottom) {

        public static final int WHOLE = 10_000;
        public static final Area ALL = new Area(0, 0, WHOLE, WHOLE);

        public Area {
            if (left < 0 || top < 0 || right > WHOLE || bottom > WHOLE || left >= right || top >= bottom) {
                throw new IllegalArgumentException("area " + left + "," + top + "," + right + "," + bottom);
            }
        }
    }

    public PicturePart {
        if (pageId == null || pageId.isBlank() || turns < 0 || turns > 3 || area == null) {
            throw new IllegalArgumentException("part of picture " + fileId);
        }
    }
}
