package com.maxsolch.shop.mail;

import com.maxsolch.shop.mail.app.MailAccount;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.infra.MailOutboxStore;
import com.maxsolch.shop.mail.infra.MailProperties;
import com.maxsolch.shop.mail.infra.MailboxStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The mailbox entered in the admin panel: checked, sealed, opened only by the server that sealed it. */
class MailboxTest {

    private final MailboxStore store = mock(MailboxStore.class);
    private final SmtpClient smtp = mock(SmtpClient.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final MailOutboxStore outbox = mock(MailOutboxStore.class);

    @BeforeEach
    void quiet() {
        when(store.find()).thenReturn(Optional.empty());
        when(outbox.health(any())).thenReturn(new MailOutboxStore.Health(0, 0, null, null));
    }

    private MailAccount account(int jwtFill) {
        byte[] secret = new byte[48];
        java.util.Arrays.fill(secret, (byte) jwtFill);
        AppProperties props = new AppProperties();
        props.getSecurity().setJwtSecret(Base64.getEncoder().encodeToString(secret));
        return new MailAccount(store, new MailProperties(), smtp, props, audit, mock(CurrentActor.class), Clock.systemUTC());
    }

    private Mailer.Status status(MailAccount account) {
        return new Mailer(outbox, smtp, account, Clock.systemUTC()).status();
    }

    @Test
    void theSavedMailboxOpensOnItsServerOnly() {
        when(smtp.signIn(any())).thenReturn(SmtpClient.SignIn.OK);
        account(1).connect(" Shop@Gmail.com ", "abcd efgh\u00a0ijkl mnop");

        verify(smtp).signIn(new Mailbox("shop@gmail.com", "abcdefghijklmnop"));
        ArgumentCaptor<MailboxStore.Row> row = ArgumentCaptor.forClass(MailboxStore.Row.class);
        verify(store).save(row.capture(), anyLong(), any());
        assertThat(row.getValue().sealedPassword()).startsWith("v1:").doesNotContain("abcdefgh");
        verify(audit).record(eq("MAIL_ACCOUNT_SET"), any(), any(), contains("shop@gmail.com"));

        when(store.find()).thenReturn(Optional.of(row.getValue()));
        assertThat(status(account(1)).from()).isEqualTo("shop@gmail.com");
        Mailer.Status copy = status(account(2));
        assertThat(copy.configured()).isFalse();
        assertThat(copy.broken()).isTrue();

        when(store.find()).thenReturn(Optional.of(new MailboxStore.Row("thief@gmail.com", row.getValue().sealedPassword())));
        assertThat(status(account(1)).broken()).as("the password is sealed to its address").isTrue();
    }

    @Test
    void aRefusedPasswordIsNotSaved() {
        when(smtp.signIn(any())).thenReturn(SmtpClient.SignIn.REFUSED);
        assertThatThrownBy(() -> account(1).connect("shop@gmail.com", "wrong")).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> account(1).connect("shop@gmail.com", "  ")).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> account(1).connect("shop", "x")).isInstanceOf(DomainException.class);
        verify(store, never()).save(any(), anyLong(), any());
    }

    @Test
    void thePasswordIsNotPrinted() {
        assertThat(new Mailbox("a@b.co", "secretword").toString()).doesNotContain("secretword");
    }
}
