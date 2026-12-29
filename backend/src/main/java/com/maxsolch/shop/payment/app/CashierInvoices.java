package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.CashierAccount;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.CashierAccountRepository;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A cashier's token and the invoices made with it change one after another, under the cashier's row: an invoice of a
 * token that is gone could be neither polled nor refunded. The bank is called outside, so an invoice is compared with
 * the token it was made with only when it is saved.
 */
@Component
class CashierInvoices {

    private final CashierAccountRepository accounts;
    private final PaymentInvoiceRepository invoices;
    private final TransactionTemplate tx;

    CashierInvoices(CashierAccountRepository accounts, PaymentInvoiceRepository invoices, TransactionTemplate tx) {
        this.accounts = accounts;
        this.invoices = invoices;
        this.tx = tx;
    }

    /** @return false = the token was changed while the bank made the invoice; nothing is saved */
    boolean save(Cashiers.Cashier madeBy, PaymentInvoice inv) {
        return Boolean.TRUE.equals(tx.execute(t -> {
            String now = accounts.findLocked(UuidUtil.toBytes(madeBy.id())).map(CashierAccount::getSealedKey).orElse(null);
            if (!Objects.equals(now, madeBy.sealed())) {
                return false;
            }
            invoices.save(inv);
            return true;
        }));
    }

    /** {@code change} sees every invoice issued so far, and none appears until it is over. */
    void changeToken(byte[] cashierId, Supplier<CashierAccount> none, Consumer<CashierAccount> change) {
        tx.executeWithoutResult(t -> change.accept(accounts.findLocked(cashierId).orElseGet(none)));
    }
}
