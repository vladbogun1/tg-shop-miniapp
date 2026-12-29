package com.maxsolch.shop.payment.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code payment} module's errors; the text of each is {@code error.payment.<NAME>} in the i18n bundles. */
public enum PaymentError implements ErrorCode {

    RETURN_TO_INVALID,
    LINK_EXPIRED,
    FILE_NOT_FOUND,
    ORDER_NOT_FOUND,
    PAYMENT_UNAVAILABLE("PAYMENT_UNAVAILABLE"),
    ORDER_NOT_FOUND_CUSTOMER,
    PAYMENT_EXPIRED("PAYMENT_EXPIRED"),
    NOT_PAYABLE("NOT_PAYABLE"),
    PAYMENT_IN_PROGRESS("PAYMENT_IN_PROGRESS"),
    PAYMENT_FAILED("PAYMENT_FAILED"),
    INVOICE_NOT_CLOSED,
    INVOICE_NOT_FOUND,
    INVOICE_NOT_PAID,
    REFUND_AMOUNT_OUT_OF_RANGE,
    ALREADY_REFUNDED,
    MONO_REFUND_REJECTED,
    MONO_REFUND_PENDING,
    REFUND_IN_PROGRESS,
    MONO_NOTHING_TO_REFUND,
    MONO_REFUND_LIMIT,
    ALL_METHODS_DISABLED,
    METHOD_FIELD_INVALID,
    METHOD_TITLE_REQUIRED,
    PREPAYMENT_NEGATIVE,
    /** {0} — what the admin typed into the deliveries of an option. */
    DELIVERY_UNKNOWN,
    DELIVERY_REQUIRED,
    // the cashiers of the sellers
    CASHIER_TOKEN_FORMAT,
    /** {0} — what the bank said. */
    CASHIER_TOKEN_REFUSED,
    /** {0} — the merchant its invoices were issued by. */
    CASHIER_OTHER_MERCHANT,
    /** {0} — the seller that already has it. */
    CASHIER_TAKEN,
    CASHIER_IS_SERVER,
    CASHIER_NONE,
    CASHIER_HAS_OPEN_INVOICES,
    CASHIER_TAX_CODES_LONG;

    private final String code;

    PaymentError() {
        this(null);
    }

    PaymentError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
