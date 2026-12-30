package com.maxsolch.shop.recap.app;

/** What the panel and the publishing script exchange about the year recap. */
public final class RecapDtos {

    private RecapDtos() {
    }

    /** {@code available}: there is a recap for the admin who asks. */
    public record RecapStatusDto(boolean available) {
    }

    /** A complete HTML document; the panel shows it in a sandboxed frame. */
    public record RecapPageDto(String html) {
    }
}
