package com.maxsolch.shop.mail.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code mail} module's errors; the text of each is {@code error.mail.<NAME>} in the i18n bundles. */
public enum MailError implements ErrorCode {

    NOT_CONFIGURED("MAIL_NOT_CONFIGURED"),
    BAD_ADDRESS("MAIL_BAD_ADDRESS"),
    PASSWORD_REQUIRED("MAIL_PASSWORD_REQUIRED"),
    LOGIN_REFUSED("MAIL_LOGIN_REFUSED"),
    UNREACHABLE("MAIL_UNREACHABLE"),
    RESEND_KEY_REQUIRED("MAIL_RESEND_KEY_REQUIRED"),
    RESEND_KEY_REFUSED("MAIL_RESEND_KEY_REFUSED"),
    RESEND_DOMAIN("MAIL_RESEND_DOMAIN"),
    RESEND_QUOTA("MAIL_RESEND_QUOTA"),
    RESEND_REFUSED("MAIL_RESEND_REFUSED");

    private final String code;

    MailError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
