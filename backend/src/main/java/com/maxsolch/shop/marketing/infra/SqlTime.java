package com.maxsolch.shop.marketing.infra;

import java.sql.Timestamp;
import java.time.Instant;

/** Null-safe conversions of nullable TIMESTAMP columns. */
final class SqlTime {

    private SqlTime() {
    }

    static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    static Timestamp timestamp(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
