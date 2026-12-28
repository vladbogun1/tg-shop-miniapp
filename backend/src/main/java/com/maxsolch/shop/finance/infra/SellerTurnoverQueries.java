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

    /**
     * The same sum as {@code OrderMoney.codMinor}. A parcel on its way back brings nothing, unless only a part of it was
     * refused: {@code uncollected_minor} is that part. What is due online ({@code OrderMoney.amountDueMinor}) comes to
     * the seller's own cashier, or to the first one when it has none; the rest is collected by the seller.
     */
    private static final String OPEN = """
            with open_orders as (
              select x.*, least(x.expected, greatest(0, x.online - x.received)) online_due from (
                select %1$s seller, greatest(0, o.received_minor) received,
                       greatest(0, o.total_minor - greatest(0, o.uncollected_minor) - greatest(0, o.received_minor)) expected,
                       case when o.payment_on_delivery = 1 or o.payment_due_at is null or o.status = 'SHIPPED'
                                 or o.balance_on_delivery = 1 and o.paid = 1 then 0
                            when o.prepayment_minor > 0 then least(o.prepayment_minor, o.total_minor)
                            else o.total_minor end online,
                       o.status in ('NEW', 'APPROVED') and coalesce(o.tracking_number, '') = '' to_ship
                from orders o
                where o.status in ('NEW', 'APPROVED', 'SHIPPED') and o.archived_at is null
                  and (o.return_status is null or o.uncollected_minor > 0)) x)
            select bin_to_uuid(y.seller) seller, sum(y.expected) expected, sum(y.to_ship) to_ship from (
              select seller, expected - online_due expected, to_ship from open_orders
              union all
              select coalesce(c.seller_id, uuid_to_bin('00000000-0000-0000-0000-000000000001')), oo.online_due, 0
              from open_orders oo left join cashiers c on c.seller_id = oo.seller where oo.online_due > 0) y
            group by y.seller""".formatted(ORDERS_SELLER);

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
