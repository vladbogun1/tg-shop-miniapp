package com.maxsolch.shop.preorder.app;

import com.maxsolch.shop.platform.util.Csv;
import com.maxsolch.shop.preorder.app.PreorderDtos.SubscriberDto;

import java.time.format.DateTimeFormatter;
import java.util.List;

/** The waiting list as a table for Excel, in Kyiv time. */
public final class PreorderCsv {

    public static final String HEADER = "product;variant;name;username;qty;status;source;createdAt;botBlocked";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private PreorderCsv() {
    }

    public static String build(List<SubscriberDto> rows, java.time.ZoneId zone) {
        Csv table = new Csv().row((Object[]) HEADER.split(";"));
        for (SubscriberDto s : rows) {
            table.row(s.productTitle(), s.variantName(), s.name(), s.username(), s.qty(), s.status(), s.source(),
                    s.createdAt() == null ? "" : s.createdAt().atZone(zone).format(TIME), s.botBlocked());
        }
        return table.toString();
    }
}
