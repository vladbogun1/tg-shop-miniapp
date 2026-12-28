package com.maxsolch.shop.finance.infra;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * SQL of the sellers' turnover: the money journal of the orders, each line counted to whoever really got the money —
 * the cashier of the invoice, the cabinet of the waybill Nova Poshta collected on, otherwise the order's seller.
 */
@Repository
public class SellerTurnoverQueries {

    /** One seller's money of the period and its open orders as they are now. */
    public record Row(long receivedMinor, long expectedMinor, int toShip) {
    }

    /** An order's seller; NULL (written by the version before V117) is the main one. */
    private static final String ORDERS_SELLER = "coalesce(o.seller_id, (select id from sellers where main = 1))";

    private static final String RECEIVED = """
            select bin_to_uuid(x.seller) seller, sum(x.amount) amount from (
              select if(m.kind = 'REFUND', -m.amount_minor, m.amount_minor) amount,
                     case when pi.id is not null then coalesce(pi.seller_id, uuid_to_bin('00000000-0000-0000-0000-000000000001'))
                          when m.channel in ('NP_COD', 'NP_PAYMENT_CONTROL') then coalesce(
                            (select coalesce(s.np_account_id, uuid_to_bin('00000000-0000-0000-0000-000000000001')) from order_shipments s where s.order_id = m.order_id and s.origin = 'API'
                             order by s.received_at is null, s.active desc, s.created_at desc limit 1), %1$s)
                          else %1$s end seller
              from order_money_movements m
              join orders o on o.id = m.order_id
              left join payment_invoices pi on pi.external_id = m.invoice_ext_id and pi.order_id = m.order_id
              where m.kind in ('PAYMENT', 'REFUND', 'CORRECTION') and m.channel not in ('EXCHANGE', 'MERGE')
                and m.occurred_at >= :from and m.occurred_at < :to) x
            group by x.seller""".formatted(ORDERS_SELLER);

    /** The same sum as {@code OrderMoney.collectableMinor} less what has arrived. */
    private static final String OPEN = """
            select bin_to_uuid(%1$s) seller,
                   sum(greatest(0, o.total_minor - greatest(0, o.uncollected_minor) - greatest(0, o.received_minor))) expected,
                   sum(o.status in ('NEW', 'APPROVED') and coalesce(o.tracking_number, '') = '') to_ship
            from orders o
            where o.status in ('NEW', 'APPROVED', 'SHIPPED') and o.archived_at is null
              and o.return_status is null
            group by 1""".formatted(ORDERS_SELLER);

    private final NamedParameterJdbcTemplate jdbc;

    public SellerTurnoverQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Row> between(Instant from, Instant to) {
        Map<String, Long> received = new HashMap<>();
        jdbc.query(RECEIVED, new MapSqlParameterSource("from", Timestamp.from(from)).addValue("to", Timestamp.from(to)),
                rs -> {
                    received.put(rs.getString("seller"), rs.getLong("amount"));
                });
        Map<String, Row> out = new HashMap<>();
        received.forEach((id, minor) -> out.put(id, new Row(minor, 0, 0)));
        jdbc.query(OPEN, rs -> {
            String id = rs.getString("seller");
            out.put(id, new Row(received.getOrDefault(id, 0L), rs.getLong("expected"), rs.getInt("to_ship")));
        });
        return out;
    }
}
