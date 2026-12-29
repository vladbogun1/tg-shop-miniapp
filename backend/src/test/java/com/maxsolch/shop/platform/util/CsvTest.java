package com.maxsolch.shop.platform.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CsvTest {

    @Test
    void formulaCellsAreNeutralisedAndSeparatorsEscaped() {
        assertThat(Csv.cell("=1+1")).isEqualTo("'=1+1");
        assertThat(Csv.cell("a;b")).isEqualTo("\"a;b\"");
        assertThat(Csv.cell("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
    }

    @Test
    void rowsAreReadByExcel() {
        assertThat(new Csv().row("a", null, 3).row(true).toString()).isEqualTo("\uFEFFa;;3\r\ntrue\r\n");
    }
}
