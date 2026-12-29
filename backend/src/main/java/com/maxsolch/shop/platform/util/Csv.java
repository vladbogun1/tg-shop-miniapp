package com.maxsolch.shop.platform.util;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * A table for Excel: UTF-8 with a BOM, {@code ;} as the separator (Ukrainian locale). Texts come from people and from other
 * shops, so a cell that starts like a formula gets a leading apostrophe.
 */
public final class Csv {

    private final StringBuilder out = new StringBuilder("\uFEFF");

    public Csv row(Object... cells) {
        out.append(Arrays.stream(cells).map(c -> cell(c == null ? "" : c.toString())).collect(Collectors.joining(";"))).append("\r\n");
        return this;
    }

    @Override
    public String toString() {
        return out.toString();
    }

    static String cell(String value) {
        if (value.isEmpty()) {
            return value;
        }
        String v = "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        boolean quoted = v.indexOf(';') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0;
        return quoted ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }
}
