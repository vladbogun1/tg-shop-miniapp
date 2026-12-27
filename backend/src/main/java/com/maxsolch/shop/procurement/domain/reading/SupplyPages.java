package com.maxsolch.shop.procurement.domain.reading;

import java.util.List;

/** The pictures of a supplier's document in the order of the upload ({@code supply_documents.file_manifest}). */
public record SupplyPages(int schemaVersion, List<Picture> pages) {

    public static final int SCHEMA = 1;
    public static final SupplyPages NONE = new SupplyPages(SCHEMA, List.of());

    /** @param turns clockwise quarter turns that make it readable; the size is that of the stored picture */
    public record Picture(long fileId, String name, String sha256, int width, int height, int turns) {

        public int turnedWidth() {
            return turns % 2 == 0 ? width : height;
        }

        public int turnedHeight() {
            return turns % 2 == 0 ? height : width;
        }
    }

    public SupplyPages {
        pages = pages == null ? List.of() : List.copyOf(pages);
    }

    public static SupplyPages of(List<Picture> pages) {
        return new SupplyPages(SCHEMA, pages);
    }
}
