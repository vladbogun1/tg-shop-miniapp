package com.maxsolch.shop.mail.api;

import com.maxsolch.shop.mail.app.MailAccount;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.app.ResendAccount;
import com.maxsolch.shop.mail.app.TestLetter;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The shop's mailbox in the settings: which one, does it send. The password only goes in, never out. */
@RestController
@RequestMapping("/api/admin/mail")
@RequiredAdmin
@Tag(name = "Admin Mail", description = "The mailbox the shop writes to customers from")
@SecurityRequirement(name = "bearer-jwt")
public class AdminMailController {

    public record TestRequest(@Size(max = 254) String to) {
    }

    /** The password is checked in the service: a failed bean validation would print the rejected value into the log. */
    public record MailboxRequest(@Size(max = 254) String address, String password) {

        @Override
        public String toString() {
            return "MailboxRequest[" + address + "]";
        }
    }

    /** Checked in the service, like the mailbox. */
    public record ResendRequest(@Size(max = 254) String address, String key) {

        @Override
        public String toString() {
            return "ResendRequest[" + address + "]";
        }
    }

    private final Mailer mailer;
    private final MailAccount account;
    private final ResendAccount resend;
    private final TestLetter test;

    public AdminMailController(Mailer mailer, MailAccount account, ResendAccount resend, TestLetter test) {
        this.mailer = mailer;
        this.account = account;
        this.resend = resend;
        this.test = test;
    }

    @GetMapping
    @Operation(summary = "Is the mailbox set up, letters waiting and given up, the last error")
    public Mailer.Status mailStatus() {
        return mailer.status();
    }

    @PutMapping
    @RequiredSuperAdmin
    @Operation(summary = "Write from this mailbox: signs in to the mail server and, when it lets in, stores the password encrypted")
    public Mailer.Status connectMailbox(@Valid @RequestBody MailboxRequest body) {
        account.connect(body.address(), body.password());
        return mailer.status();
    }

    @DeleteMapping
    @RequiredSuperAdmin
    @Operation(summary = "Forget the mailbox entered here; the server's own one (MAIL_*), if any, is used again")
    public Mailer.Status disconnectMailbox() {
        account.disconnect();
        return mailer.status();
    }

    @PutMapping("/resend")
    @RequiredSuperAdmin
    @Operation(summary = "Send through Resend first: mails a check letter to the shop's mailbox and, when Resend takes it, stores the key encrypted")
    public Mailer.Status connectResend(@Valid @RequestBody ResendRequest body) {
        resend.connect(body.address(), body.key());
        return mailer.status();
    }

    @DeleteMapping("/resend")
    @RequiredSuperAdmin
    @Operation(summary = "Forget the Resend key; letters go from the shop's mailbox")
    public Mailer.Status disconnectResend() {
        resend.disconnect();
        return mailer.status();
    }

    @PostMapping("/test")
    @Operation(summary = "Send a test letter now (to = empty: to the shop's own mailbox) the way letters go first, and return the answer")
    public Mailer.Sent sendTestMail(@Valid @RequestBody(required = false) TestRequest body) {
        return test.send(body == null ? null : body.to());
    }
}
