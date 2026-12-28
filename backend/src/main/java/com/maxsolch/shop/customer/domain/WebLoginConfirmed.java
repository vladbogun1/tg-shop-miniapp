package com.maxsolch.shop.customer.domain;

/**
 * Published when the person pressed the right number in the bot: from here on it is known whose browser started this
 * login, even if they never come back to that tab.
 */
public record WebLoginConfirmed(byte[] loginId, long telegramUserId) {
}
