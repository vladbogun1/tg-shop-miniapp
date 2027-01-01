package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.order.domain.PaymentTerms.Choice;
import com.maxsolch.shop.order.domain.PaymentTerms.Mode;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** «Изменить оплату»: what is due online, on delivery, and whether the parcel may go, for every choice. */
class PaymentTermsTest {

    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
    private static final Instant DUE = NOW.plus(Duration.ofHours(24));

    /** A prepaid order: 100 ₴ of 2 600 ₴ received. */
    private static Order prepaid() {
        Order o = order(OrderStatus.APPROVED, 10_000);
        OrderFixtures.set(o, "paid", true);
        return o;
    }

    private static Order order(OrderStatus status, long received) {
        Order o = new Order();
        OrderFixtures.set(o, "status", status);
        OrderFixtures.set(o, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(o, "totalMinor", 260_000L);
        OrderFixtures.set(o, "prepaymentMinor", 10_000L);
        OrderFixtures.set(o, "receivedMinor", received);
        OrderFixtures.set(o, "paymentDueAt", NOW.minusSeconds(60));
        OrderFixtures.set(o, "topupNotice", "1:ONLINE");
        return o;
    }

    private static void apply(Order o, Mode mode, long amount, boolean optional) {
        long prepayment = PaymentTerms.prepaymentMinor(o, new Choice(mode, amount, optional));
        o.changePaymentTerms(null, "x", prepayment, optional && mode != Mode.REST_ON_DELIVERY,
                PaymentTerms.deadline(o, DUE));
    }

    @ParameterizedTest
    @CsvSource({
            // mode, amount, optional -> due online, the whole rest at the post if nothing more comes, shipping blocked
            "FULL, 0, false, 250000, true, 250000:ONLINE",
            "FULL, 0, true, 250000, false, 250000:COD",
            "CUSTOM, 90000, false, 90000, true, 90000:ONLINE",
            "CUSTOM, 90000, true, 90000, false, 90000:COD",
            "CUSTOM, 250000, false, 250000, true, 250000:ONLINE",
            "REST_ON_DELIVERY, 0, false, 0, false,",
            "REST_ON_DELIVERY, 0, true, 0, false,"})
    void prepaidOrder(Mode mode, long amount, boolean optional, long due, boolean blocked, String notice) {
        Order o = prepaid();
        apply(o, mode, amount, optional);
        assertThat(OrderMoney.amountDueMinor(o)).isEqualTo(due);
        assertThat(OrderMoney.codMinor(o)).isEqualTo(250_000);
        assertThat(OrderMoney.onlinePaymentMissing(o)).isEqualTo(blocked);
        assertThat(OrderMoney.topUpNotice(o)).isEqualTo(notice);
        assertThat(o.getTopupNotice()).isNull();
        assertThat(o.getPaymentDueAt()).isEqualTo(DUE);
    }

    @ParameterizedTest
    @CsvSource({"FULL, 0, 260000", "CUSTOM, 50000, 50000", "REST_ON_DELIVERY, 0, 10000"})
    void unpaidOrder_waitsForTheNewSum(Mode mode, long amount, long due) {
        Order o = order(OrderStatus.NEW, 0);
        apply(o, mode, amount, false);
        assertThat(OrderMoney.amountDueMinor(o)).isEqualTo(due);
        assertThat(OrderMoney.onlinePaymentMissing(o)).isTrue();
    }

    @Test
    void secondChange_countsFromWhatHasArrived() {
        Order o = prepaid();
        apply(o, Mode.CUSTOM, 90_000, false);
        OrderFixtures.set(o, "receivedMinor", 100_000L);
        assertThat(OrderMoney.amountDueMinor(o)).isZero();
        assertThat(OrderMoney.codMinor(o)).isEqualTo(160_000);

        apply(o, Mode.FULL, 0, false);
        assertThat(OrderMoney.amountDueMinor(o)).isEqualTo(160_000);
    }

    @Test
    void cashAtPickup_toOnline() {
        Order o = order(OrderStatus.APPROVED, 0);
        OrderFixtures.set(o, "deliveryMethod", DeliveryMethod.PICKUP);
        o.choosePaymentOnDelivery(null, "Наличными");
        apply(o, Mode.FULL, 0, false);
        assertThat(OrderMoney.amountDueMinor(o)).isEqualTo(260_000);
        refused(o, Mode.CUSTOM, 50_000, false, OrderError.PAYMENT_TERMS_PICKUP);
        refused(o, Mode.REST_ON_DELIVERY, 0, false, OrderError.PAYMENT_TERMS_PICKUP);
        refused(o, Mode.FULL, 0, true, OrderError.PAYMENT_TERMS_OPTIONAL);
    }

    @Test
    void optional_onlyForAPaidOrderOfACustomerWithAnAccount() {
        refused(order(OrderStatus.NEW, 0), Mode.FULL, 0, true, OrderError.PAYMENT_TERMS_OPTIONAL);
        Order guest = prepaid();
        OrderFixtures.set(guest, "guestLocale", "uk");
        refused(guest, Mode.CUSTOM, 50_000, true, OrderError.PAYMENT_TERMS_OPTIONAL);
        apply(guest, Mode.FULL, 0, false);
        assertThat(OrderMoney.onlinePaymentMissing(guest)).isTrue();
    }

    @Test
    void sumOutOfRange() {
        refused(prepaid(), Mode.CUSTOM, 0, false, OrderError.PAYMENT_TERMS_AMOUNT);
        refused(prepaid(), Mode.CUSTOM, -5, false, OrderError.PAYMENT_TERMS_AMOUNT);
        refused(prepaid(), Mode.CUSTOM, 250_001, false, OrderError.PAYMENT_TERMS_AMOUNT);
        refused(order(OrderStatus.NEW, 0), Mode.CUSTOM, 9_999, false, OrderError.PAYMENT_TERMS_AMOUNT);
    }

    @Test
    void notForPaidInFull_refunded_exchanged_orShipped() {
        refused(order(OrderStatus.APPROVED, 260_000), Mode.FULL, 0, false, OrderError.PAYMENT_TERMS_NOTHING_LEFT);
        Order refunded = prepaid();
        OrderFixtures.set(refunded, "refundedMinor", 5_000L);
        refused(refunded, Mode.FULL, 0, false, OrderError.PAYMENT_TERMS_NOT_ALLOWED);
        Order exchange = prepaid();
        OrderFixtures.set(exchange, "exchangeOfOrderId", new byte[16]);
        refused(exchange, Mode.FULL, 0, false, OrderError.PAYMENT_TERMS_NOT_ALLOWED);
        Order shipped = prepaid();
        OrderFixtures.set(shipped, "status", OrderStatus.SHIPPED);
        assertThatThrownBy(() -> apply(shipped, Mode.FULL, 0, false)).isInstanceOf(DomainException.class);
    }

    @Test
    void aPostponedOrderKeepsItsLaterDeadline() {
        Order o = order(OrderStatus.NEW, 0);
        PaymentPostponement.postpone(o, 7, NOW);
        apply(o, Mode.FULL, 0, false);
        assertThat(o.getPaymentDueAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    private static void refused(Order o, Mode mode, long amount, boolean optional, OrderError error) {
        assertThatThrownBy(() -> apply(o, mode, amount, optional))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(error));
    }
}
