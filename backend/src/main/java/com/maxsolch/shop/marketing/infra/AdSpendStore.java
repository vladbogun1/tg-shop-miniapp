package com.maxsolch.shop.marketing.infra;

import com.maxsolch.shop.marketing.domain.AdSpend;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

/** Table {@code ad_spend}: one amount per link and day. */
@Repository
public class AdSpendStore {

    private final JdbcTemplate jdbc;

    public AdSpendStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Sets the day's total (typing it again replaces, never adds). */
    public void put(AdSpend s, Long adminId) {
        jdbc.update("insert into ad_spend (link_id, spend_date, amount_minor, input_currency, input_minor, fx_rate, "
                        + "updated_by) values (?,?,?,?,?,?,?) as n on duplicate key update amount_minor = n.amount_minor, "
                        + "input_currency = n.input_currency, input_minor = n.input_minor, fx_rate = n.fx_rate, "
                        + "updated_by = n.updated_by",
                s.linkId(), Date.valueOf(s.date()), s.amountMinor(), s.currency(), s.inputMinor(), s.fxRate(), adminId);
    }

    public boolean remove(long linkId, LocalDate date) {
        return jdbc.update("delete from ad_spend where link_id = ? and spend_date = ?", linkId, Date.valueOf(date)) > 0;
    }

    /** Spend of the days {@code from..to} (both included), newest day first. */
    public List<AdSpend> between(LocalDate from, LocalDate to) {
        return jdbc.query("select link_id, spend_date, amount_minor, input_currency, input_minor, fx_rate from ad_spend "
                        + "where spend_date between ? and ? order by spend_date desc",
                (rs, i) -> new AdSpend(rs.getLong(1), rs.getDate(2).toLocalDate(), rs.getLong(3), rs.getString(4),
                        rs.getLong(5), rs.getBigDecimal(6)), Date.valueOf(from), Date.valueOf(to));
    }

    /** Hryvnias per dollar of the latest dollar entry; null when there was none. */
    public BigDecimal lastRate() {
        return jdbc.queryForList("select fx_rate from ad_spend where fx_rate is not null "
                + "order by updated_at desc, id desc limit 1", BigDecimal.class).stream().findFirst().orElse(null);
    }
}
