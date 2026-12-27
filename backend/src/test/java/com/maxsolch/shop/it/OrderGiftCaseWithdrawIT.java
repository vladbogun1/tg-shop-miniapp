package com.maxsolch.shop.it;

import com.maxsolch.shop.gift.app.GiftCaseService;
import com.maxsolch.shop.order.app.AdminOrderGiftCase;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderGiftCases;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** «Убрать» at a case with a discount on a real database: the code dies, the record goes, another case can be given. */
class OrderGiftCaseWithdrawIT extends AbstractMysqlIT {

    @Autowired
    Checkout checkout;
    @Autowired
    OrderGiftCases giftCases;
    @Autowired
    GiftCaseService opening;
    @Autowired
    AdminOrderGiftCase admin;

    /** Discounts only in the two tiers the test gives, so the draw has one outcome. */
    @BeforeEach
    void discountPrizes() {
        jdbc.update("UPDATE gift_case_items SET active = FALSE");
        jdbc.update("""
                INSERT INTO gift_case_items (tier, kind, discount_uah, rarity, weight, sort_order)
                VALUES ('BRONZE', 'DISCOUNT', 150, 'COMMON', 1000000, 77), ('SILVER', 'DISCOUNT', 250, 'COMMON', 1000000, 77)
                """);
    }

    @AfterEach
    void dropPrizes() {
        SecurityContextHolder.clearContext();
        jdbc.update("DELETE FROM gift_case_items WHERE sort_order = 77");
        jdbc.update("UPDATE gift_case_items SET active = TRUE");
    }

    @Test
    void openedDiscountCase_isTakenBack_andAnotherOneIsGiven() {
        Order o = orderWithOpenedBronzeCase(9_301, "+380674440301");
        String code = codeOf(o);
        long total = longOf("total_minor", o.getId());
        // The audit entry is written only for a signed-in admin.
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthPrincipal(9_399, Role.ADMIN), null, List.of()));

        admin.withdraw(UuidUtil.toString(o.getId()));

        assertThat(promo(code).get("active")).isEqualTo(false);
        assertThat(records(o)).isZero();
        Map<String, Object> row = caseOf(o);
        assertThat(row.get("gift_case_status")).isNull();
        assertThat(row.get("gift_case_opened_at")).isNull();
        assertThat(row.get("gift_tier")).isNull();
        assertThat(longOf("total_minor", o.getId())).isEqualTo(total);
        assertThat(jdbc.queryForObject("SELECT details FROM admin_audit_log WHERE action = 'ORDER_GIFT_CASE_REMOVE' AND entity_id = ?",
                String.class, UuidUtil.toString(o.getId()))).contains("BRONZE").contains(code);

        giftCases.grantGiftCase(o.getId(), "SILVER", false, "it");

        assertThat(caseOf(o)).containsEntry("gift_case_status", "SEALED").containsEntry("gift_tier", "SILVER");
        opening.open(o.getId(), "uk");
        assertThat(codeOf(o)).isNotNull().isNotEqualTo(code);
        assertThat(promo(codeOf(o)).get("active")).isEqualTo(true);
    }

    @Test
    void usedCode_keepsTheCase() {
        Order o = orderWithOpenedBronzeCase(9_302, "+380674440302");
        String code = codeOf(o);
        jdbc.update("UPDATE promo_codes SET uses_count = 1 WHERE code = ?", code);

        assertThatThrownBy(() -> giftCases.withdrawGiftCase(o.getId()))
                .isInstanceOf(DomainException.BadRequest.class).hasMessageContaining(code);

        assertThat(promo(code).get("active")).isEqualTo(true);
        assertThat(records(o)).isEqualTo(1);
        assertThat(caseOf(o)).containsEntry("gift_case_status", "OPENED").containsEntry("gift_tier", "BRONZE");
    }

    private Order orderWithOpenedBronzeCase(long tg, String phone) {
        Order o = checkout.createOrder(checkout(tg, phone, product(10_000, 2), 1));
        giftCases.grantGiftCase(o.getId(), "BRONZE", false, "it");
        jdbc.update("UPDATE orders SET paid = TRUE WHERE id = ?", (Object) o.getId());
        opening.open(o.getId(), "uk");
        return o;
    }

    private String codeOf(Order o) {
        return jdbc.queryForObject("SELECT promo_code FROM order_gift_cases WHERE order_id = ?", String.class, (Object) o.getId());
    }

    private int records(Order o) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM order_gift_cases WHERE order_id = ?", Integer.class, (Object) o.getId());
        return n == null ? -1 : n;
    }

    private Map<String, Object> promo(String code) {
        return jdbc.queryForMap("SELECT active, uses_count FROM promo_codes WHERE code = ?", code);
    }

    private Map<String, Object> caseOf(Order o) {
        return jdbc.queryForMap("SELECT gift_case_status, gift_case_opened_at, gift_tier FROM orders WHERE id = ?", (Object) o.getId());
    }
}
