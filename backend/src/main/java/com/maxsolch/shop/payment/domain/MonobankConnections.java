package com.maxsolch.shop.payment.domain;

/**
 * monobank acquiring by token. The only way to a {@link MonobankGateway}: whoever calls the bank has to say whose
 * cashier it is ({@code Cashiers} knows).
 */
public interface MonobankConnections {

    /** {@code token} null = no cashier to work with: {@link MonobankGateway#isEnabled} is false, calls are refused. */
    MonobankGateway api(String token);

    /** {@code MONOBANK_TOKEN} of the server, or null. */
    String serverToken();
}
