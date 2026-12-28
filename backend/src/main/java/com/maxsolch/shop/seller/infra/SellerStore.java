package com.maxsolch.shop.seller.infra;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.seller.domain.SellerYear;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tables {@code sellers} and {@code seller_years}. Joins the caller's transaction. */
@Repository
public class SellerStore {

    private final JdbcTemplate jdbc;

    public SellerStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The main one first, then as they were added. */
    public List<Seller> all() {
        return jdbc.query("select bin_to_uuid(id) id, name, share, main from sellers "
                        + "order by main is null, created_at, id",
                (rs, i) -> new Seller(rs.getString("id"), rs.getString("name"), rs.getInt("share"), rs.getBoolean("main")));
    }

    public void add(byte[] id, String name) {
        jdbc.update("insert into sellers (id, name) values (?, ?)", id, name);
    }

    public void rename(byte[] id, String name) {
        jdbc.update("update sellers set name = ? where id = ?", name, id);
    }

    public void remove(byte[] id) {
        jdbc.update("delete from sellers where id = ?", (Object) id);
    }

    /**
     * One at a time: the unique key allows no second. A cabinet added by the version before V117 (while it was being
     * replaced, or after a rollback) has no seller yet: without one the shop would be left with no main seller at all.
     */
    public void makeMain(byte[] id, String name) {
        jdbc.update("insert ignore into sellers (id, name) values (?, ?)", id, name);
        jdbc.update("update sellers set main = null where main = 1");
        jdbc.update("update sellers set main = 1 where id = ?", (Object) id);
    }

    public void setShare(byte[] id, int share) {
        jdbc.update("update sellers set share = ? where id = ?", share, id);
    }

    /** By seller id; a seller without a row has no limit. */
    public Map<String, SellerYear> years(int year) {
        Map<String, SellerYear> out = new HashMap<>();
        jdbc.query("select seller_id, limit_minor, other_income_minor from seller_years where year = ?", rs -> {
            out.put(UuidUtil.toString(rs.getBytes(1)),
                    new SellerYear(rs.getObject(2) == null ? null : rs.getLong(2), rs.getLong(3)));
        }, year);
        return out;
    }

    public void setYear(byte[] id, int year, SellerYear y) {
        jdbc.update("insert into seller_years (seller_id, year, limit_minor, other_income_minor) values (?, ?, ?, ?) as n "
                        + "on duplicate key update limit_minor = n.limit_minor, other_income_minor = n.other_income_minor",
                id, year, y.limitMinor(), y.otherIncomeMinor());
    }
}
