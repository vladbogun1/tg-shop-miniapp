package com.maxsolch.shop.preorder.app;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PreorderCsvTest {

    @Test
    void emptyExportHasBomAndHeader() {
        String csv = PreorderCsv.build(List.of(), java.time.ZoneId.of("Europe/Kyiv"));

        assertThat(csv).startsWith("﻿product;variant;name;username;qty;status;source;createdAt;botBlocked");
    }
}
