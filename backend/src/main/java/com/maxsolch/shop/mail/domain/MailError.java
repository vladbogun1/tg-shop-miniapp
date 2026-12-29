package com.maxsolch.shop.mail.domain;

import com.maxsolch.shop.platform.error.ErrorCode;

/** Reasons of the {@code mail} module's errors; the text of each is {@code error.mail.<NAME>} in the i18n bundles. */
public enum MailError implements ErrorCode {

    NOT_CONFIGURED("MAIL_NOT_CONFIGURED"),
    BAD_ADDRESS("MAIL_BAD_ADDRESS"),
    PASSWORD_REQUIRED("MAIL_PASSWORD_REQUIRED"),
    LOGIN_REFUSED("MAIL_LOGIN_REFUSED"),
    UNREACHABLE("MAIL_UNREACHABLE"),
    RELAY_KEY_REQUIRED("MAIL_RELAY_KEY_REQUIRED"),
    RELAY_KEY_REFUSED("MAIL_RELAY_KEY_REFUSED"),
    RELAY_DOMAIN("MAIL_RELAY_DOMAIN"),
    RELAY_QUOTA("MAIL_RELAY_QUOTA"),
    RELAY_REFUSED("MAIL_RELAY_REFUSED");

    private final String code;

    MailError(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
