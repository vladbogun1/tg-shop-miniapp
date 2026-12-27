package com.maxsolch.shop.procurement.domain.evidence;

import java.util.List;

/** One look at the pictures of a document: blocks as they are printed, nothing computed and nothing merged. */
public record Reading(List<ReadPage> pages) {

    public Reading {
        pages = List.copyOf(pages);
    }

    public ReadPage page(String pageId) {
        return pages.stream().filter(p -> p.pageId().equals(pageId)).findFirst().orElse(null);
    }

    /** @param visibleItems how many goods the reader counted; null when it did not count */
    public record ReadPage(String pageId, Integer visibleItems, List<Block> blocks, List<Unread> unread) {
        public ReadPage {
            blocks = List.copyOf(blocks);
            unread = List.copyOf(unread);
        }
    }

    public enum Kind {
        SELLER, ORDER_NO, DATE, CURRENCY, ITEM, ITEM_COUNT, SUBTOTAL, DISCOUNT, COUPON, FREIGHT, FEE, ROUNDING, TOTAL,
        STRUCK_PRICE, SERVICE, UNKNOWN;

        boolean takesOff() {
            return this == DISCOUNT || this == COUPON;
        }

        boolean charges() {
            return this == FREIGHT || this == FEE;
        }
    }

    /** A place on the picture, in thousandths of its width and height. */
    public record Box(int left, int top, int right, int bottom) {

        /** The share of the lower of the two that the other covers vertically: columns do not matter in a list. */
        double sameRow(Box o) {
            int common = Math.min(bottom, o.bottom) - Math.max(top, o.top);
            int lower = Math.max(1, Math.min(bottom - top, o.bottom - o.top));
            return Math.max(0, common) / (double) lower;
        }
    }

    /** All values are strings as printed; null — not there or not readable. */
    public record Block(Kind kind, String raw, Box box, String title, String titleRu, String variant, String variantRu,
                        String sku, String qty, String setSize, String unitPrice, String lineTotal, String amount,
                        String currency, String scope, Boolean included, boolean cutTop, boolean cutBottom) {
    }

    /** A place the reader could not make out. */
    public record Unread(Box box, String raw, String reason) {
    }
}
